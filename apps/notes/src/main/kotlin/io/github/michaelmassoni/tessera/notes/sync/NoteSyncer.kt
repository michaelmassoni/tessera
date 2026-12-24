package io.github.michaelmassoni.tessera.notes.sync

import io.github.michaelmassoni.tessera.core.dav.DavClient
import io.github.michaelmassoni.tessera.core.dav.SyncException
import io.github.michaelmassoni.tessera.core.dav.SyncProblem
import io.github.michaelmassoni.tessera.core.dav.SyncProblems
import io.github.michaelmassoni.tessera.core.dav.isDeleted
import io.github.michaelmassoni.tessera.core.dav.isSuccess
import io.github.michaelmassoni.tessera.core.dav.stopsSync
import io.github.michaelmassoni.tessera.core.settings.DataFile
import io.github.michaelmassoni.tessera.notes.data.NoteRepository
import io.github.michaelmassoni.tessera.notes.engine.Note
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE

/** What this phone and the server agreed on, kept between syncs. */
@Serializable
data class SyncState(
    val notes: List<SyncedNote> = emptyList(),
    /** Images on the server that this phone put there or fetched. */
    val images: Set<String> = emptySet(),
)

/**
 * One sync of the notes with [folder] on the server (docs/notes.md, Sync). [NoteSync] decides, this does.
 * Blocking: call off the main thread, one at a time.
 */
class NoteSyncer(
    private val repository: NoteRepository,
    private val client: DavClient,
    private val folder: String,
    /** Where [SyncState] is kept: outside backups, as a restored one would take old notes for new edits. */
    stateFile: File,
    private val images: File,
    /** The note being edited, which waits: its editor would write over what came down. */
    private val editing: () -> String? = { null },
    /** The title of the phone's version when both sides changed. */
    private val conflictTitle: (String) -> String = { "$it (from this phone)" },
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val file = DataFile(stateFile)
    private val problems = SyncProblems()
    private var state = SyncState()

    /** Something came down for the note being edited, for a sync after that. */
    var waiting = false
        private set

    /** @throws SyncException with the first problem, after doing what could be done. */
    fun sync() {
        if (!repository.loaded.value) repository.load()
        state =
            try {
                read(file)
            } catch (e: IOException) {
                throw SyncException(SyncProblem.Other, "Can't read the sync state", cause = e)
            }
        val remote = remoteFiles()
        for (known in state.notes.filter { it.justWritten && remote[it.file] == it.etag }) lookAgain(known)
        val steps = NoteSync.plan(repository.notes.value, state.notes, remote, repository.complete)
        // Files first: one may turn out to be a note that's here already (after a restore, or signing in again).
        val (uploads, others) = steps.partition { it is SyncStep.Upload }
        for (step in others + uploads) problems.carryOn { run(step, remote.keys) }
        // One that couldn't be fetched with its note, or went missing here.
        for (known in state.notes) problems.carryOn { repository.get(known.note.id)?.let(::downloadImages) }
        problems.carryOn { removeUnusedImages() }
        problems.report()
    }

    /** The ETags of the note files by name. */
    private fun remoteFiles(): Map<String, String> {
        val files = client.files(folder)
        if (files == null) {
            // Gone with everything in it: more likely moved or not mounted than every note deleted.
            if (state.notes.isNotEmpty()) throw SyncException(SyncProblem.Other, "The notes folder is gone")
            makeFolder(folder)
            return emptyMap()
        }
        return files
            .filter { !it.isCollection && it.etag != null }
            .associate { name(it.href) to it.etag!! }
            .filterKeys { (it.endsWith(".md", true) || it.endsWith(".txt", true)) && !it.startsWith(".") }
    }

    /** Whether a file is still the version its ETag was noted for; if not, it's one that changed there. */
    private fun lookAgain(known: SyncedNote) {
        val got =
            try {
                client.download(href(known.file)) ?: return
            } catch (e: SyncException) {
                if (e.stopsSync) throw e
                null
            }
        if (got != null && got.content.decodeToString() == known.text) {
            remember(known.copy(etag = got.etag ?: known.etag, justWritten = got.justWritten))
        } else {
            remember(known.copy(etag = UNKNOWN, justWritten = false))
        }
    }

    private fun run(
        step: SyncStep,
        remote: Set<String>,
    ) {
        when (step) {
            is SyncStep.Upload -> upload(step, remote)
            is SyncStep.Download -> download(step, remote)
            is SyncStep.DeleteFile -> deleteFile(step.known)
            is SyncStep.TrashNote -> trash(step.known)
            is SyncStep.Forget -> forget(step.known)
        }
    }

    private fun upload(
        step: SyncStep.Upload,
        remote: Set<String>,
    ) {
        val note = step.note
        // A file that just came down was this note, or it changed again: the next sync looks once more.
        if (step.known == null && state.notes.any { it.note.id == note.id && it.file in remote }) return
        if (repository.get(note.id) != note) return
        uploadImages(note)
        val name = step.known?.file ?: NoteFile.fileName(note, remote + state.notes.map { it.file })
        val text = NoteFile.encode(note, step.known?.text)
        val reply = client.upload(href(name), text.toByteArray(), MARKDOWN, step.known?.etag)
        // 412: changed there meanwhile. The next sync sees both changes.
        if (reply.code == 412) return
        if (!reply.isSuccess) return problems.refused("PUT", reply)
        val etag = reply.etag
        if (etag != null) {
            remember(SyncedNote(name, etag, text, note, justWritten = true))
        } else {
            // It didn't say: read the file back, and trust the ETag only if it's still what was sent.
            val back = client.download(href(name))
            val known = back?.etag?.takeIf { back.content.decodeToString() == text } ?: UNKNOWN
            remember(SyncedNote(name, known, text, note, justWritten = true))
        }
    }

    private fun download(
        step: SyncStep.Download,
        remote: Set<String>,
    ) {
        val known = step.known
        if (known != null && isEditing(known.note.id)) return
        val got = client.download(href(step.file)) ?: return
        val text = got.content.decodeToString()
        if (known != null && text == known.text) {
            // Only its ETag is new (Apache changes a file's a second after it's written): nothing changed there.
            val same = known.copy(etag = got.etag ?: step.etag, justWritten = got.justWritten)
            remember(same)
            step.keep?.let { upload(SyncStep.Upload(it, same), remote) }
            return
        }
        val ids = state.notes.filter { it.file != step.file }.mapTo(mutableSetOf()) { it.note.id }
        val note = NoteFile.decode(text, step.file, known?.note?.id ?: repository.newId(), now()) { it in ids }
        // A file whose id was changed elsewhere is still the same note here.
        val read = if (known != null) note.copy(id = known.note.id) else note
        val here = repository.get(read.id)
        if (isEditing(read.id)) return
        downloadImages(read)
        // The phone's version is kept beside the server's when both changed, or when they've never met and differ.
        val keep = step.keep ?: here.takeIf { known == null && it != null && !sameContent(it, read) }
        // Edited since the plan was made: left for the next sync.
        if (known != null && here != null && here != (step.keep ?: known.note)) return
        val copy = keep?.copy(id = repository.newId(), title = conflictTitle(keep.title), reminderAt = null, pinned = false)
        // Saved first: cut off here, there's one copy too many, not one too few.
        if (copy != null) repository.save(copy, touch = false)
        if (!repository.replace(here, read)) {
            copy?.let { repository.delete(it.id) }
            return
        }
        remember(SyncedNote(step.file, got.etag ?: step.etag, text, read, got.justWritten))
        if (copy != null) upload(SyncStep.Upload(copy, null), remote)
    }

    private fun isEditing(id: String) = (id == editing()).also { if (it) waiting = true }

    private fun sameContent(
        a: Note,
        b: Note,
    ) = a.title.trim() == b.title.trim() && a.body.trim() == b.body.trim() && a.checklist == b.checklist && a.images == b.images

    private fun deleteFile(known: SyncedNote) {
        // Brought back meanwhile (Undo).
        if (repository.get(known.note.id) != null) return
        val reply = client.delete(href(known.file), known.etag)
        // 412: changed there meanwhile, so it comes back at the next sync.
        if (reply.code == 412) return
        if (reply.isDeleted) forget(known) else problems.refused("DELETE", reply)
    }

    private fun trash(known: SyncedNote) {
        if (isEditing(known.note.id)) return
        val trashed = known.note.copy(trashedAt = known.note.trashedAt ?: now(), pinned = false)
        if (repository.replace(known.note, trashed)) forget(known)
    }

    // ---- Images: never changed once made, so there's nothing to compare ----

    private fun uploadImages(note: Note) {
        for (name in note.images) {
            val image = File(images, name)
            if (name in state.images || !image.exists()) continue
            val type = if (name.endsWith(".png")) "image/png" else "image/jpeg"
            var reply = client.upload(href(IMAGES + name), image.readBytes(), type, null)
            if (reply.code == 409 || reply.code == 404) {
                makeFolder(folder + IMAGES)
                reply = client.upload(href(IMAGES + name), image.readBytes(), type, null)
            }
            // 412: it's there already.
            if (!reply.isSuccess && reply.code != 412) throw SyncException(SyncProblem.Other, "PUT ${reply.code}", reply.code)
            save(state.copy(images = state.images + name))
        }
    }

    private fun downloadImages(note: Note) {
        for (name in note.images) {
            val image = File(images, name)
            if (!image.exists()) {
                // One that isn't there (yet) doesn't hold up the note.
                val got = client.download(href(IMAGES + name)) ?: continue
                images.mkdirs()
                val temp = File(images, "$name.tmp")
                try {
                    temp.writeBytes(got.content)
                    Files.move(temp.toPath(), image.toPath(), ATOMIC_MOVE)
                } catch (e: IOException) {
                    temp.delete()
                    throw SyncException(SyncProblem.Other, "Can't save an image", cause = e)
                }
            }
            if (name !in state.images) save(state.copy(images = state.images + name))
        }
    }

    private fun removeUnusedImages() {
        if (!repository.complete) return
        val used =
            (repository.notes.value.values + state.notes.map { it.note })
                .flatMapTo(mutableSetOf()) { it.images }
        for (name in state.images - used) {
            val reply = client.delete(href(IMAGES + name), null)
            if (reply.isDeleted) save(state.copy(images = state.images - name)) else problems.refused("DELETE", reply)
        }
    }

    // ---- State ----

    private fun remember(note: SyncedNote) =
        save(state.copy(notes = state.notes.filterNot { it.file == note.file || it.note.id == note.note.id } + note))

    private fun forget(note: SyncedNote) = save(state.copy(notes = state.notes - note))

    /** Kept after every step: a sync that's cut off carries on where it was. */
    private fun save(next: SyncState) {
        state = next
        try {
            file.write(json.encodeToString(SyncState.serializer(), next))
        } catch (e: IOException) {
            throw SyncException(SyncProblem.Other, "Can't save the sync state", cause = e)
        }
    }

    private fun makeFolder(url: String) {
        val reply = client.makeFolder(url)
        // 405: it's there already.
        if (!reply.isSuccess && reply.code != 405) throw SyncException(SyncProblem.Other, "MKCOL ${reply.code}", reply.code)
    }

    private fun href(name: String) = folder + name.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

    private fun name(href: String): String = URI(href).path.trimEnd('/').substringAfterLast('/')

    companion object {
        private const val IMAGES = "images/"
        private const val MARKDOWN = "text/markdown; charset=utf-8"

        /** No server's ETag: the next sync takes the file as changed there and looks. */
        private const val UNKNOWN = "unknown"
        private val json = Json { ignoreUnknownKeys = true }

        private fun read(file: DataFile): SyncState = file.read { json.decodeFromString(SyncState.serializer(), it) } ?: SyncState()

        /** Whether [notes] has anything the server hasn't, going by the last sync. */
        fun hasChanges(
            stateFile: File,
            notes: Map<String, Note>,
        ): Boolean =
            try {
                val known = read(DataFile(stateFile)).notes
                NoteSync.plan(notes, known, known.associate { it.file to it.etag }, complete = true).isNotEmpty()
            } catch (_: IOException) {
                false
            }
    }
}
