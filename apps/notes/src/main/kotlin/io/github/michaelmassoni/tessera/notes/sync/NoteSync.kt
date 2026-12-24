package io.github.michaelmassoni.tessera.notes.sync

import io.github.michaelmassoni.tessera.notes.engine.Note
import kotlinx.serialization.Serializable

/** A file on the server as this phone last had it: both sides were the same then. */
@Serializable
data class SyncedNote(
    val file: String,
    val etag: String,
    /** The file's text, for the front matter to keep. */
    val text: String,
    val note: Note,
    /** Written just before [etag] was read, so another phone's version may have the same one: the file is read again. */
    val justWritten: Boolean = false,
)

/** What one note needs. Files are named as on the server. */
sealed interface SyncStep {
    data class Upload(
        val note: Note,
        /** Null for a new file. */
        val known: SyncedNote?,
    ) : SyncStep

    data class Download(
        val file: String,
        val etag: String,
        val known: SyncedNote?,
        /** Changed on both sides: the phone's version is kept as a note of its own. */
        val keep: Note? = null,
    ) : SyncStep

    /** Deleted here, and unchanged there. */
    data class DeleteFile(
        val known: SyncedNote,
    ) : SyncStep

    /** Deleted there, and unchanged here: it goes to Trash, so it can still be brought back. */
    data class TrashNote(
        val known: SyncedNote,
    ) : SyncStep

    /** Gone on both sides. */
    data class Forget(
        val known: SyncedNote,
    ) : SyncStep
}

/** Decides what a sync does. Pure, so it's unit tested. Nothing either side wrote is ever dropped. */
object NoteSync {
    /**
     * [remote] is every note file's ETag by name. [complete] is whether [notes] is every note there is: if one
     * couldn't be read, a missing note may not have been deleted, so no file is.
     */
    fun plan(
        notes: Map<String, Note>,
        known: List<SyncedNote>,
        remote: Map<String, String>,
        complete: Boolean,
    ): List<SyncStep> {
        val steps = mutableListOf<SyncStep>()
        for (k in known) {
            val note = notes[k.note.id]
            val etag = remote[k.file]
            val changedHere = note != null && note != k.note
            val changedThere = etag != null && etag != k.etag
            when {
                etag == null && note == null -> steps += SyncStep.Forget(k)
                etag == null && changedHere -> steps += SyncStep.Upload(note, null)
                etag == null -> steps += SyncStep.TrashNote(k)
                note == null && changedThere -> steps += SyncStep.Download(k.file, etag, k)
                note == null -> if (complete) steps += SyncStep.DeleteFile(k)
                changedThere -> steps += SyncStep.Download(k.file, etag, k, keep = note.takeIf { changedHere })
                changedHere -> steps += SyncStep.Upload(note, k)
            }
        }
        val files = known.mapTo(mutableSetOf()) { it.file }
        val ids = known.mapTo(mutableSetOf()) { it.note.id }
        remote.filterKeys { it !in files }.forEach { (file, etag) -> steps += SyncStep.Download(file, etag, null) }
        // Something in Trash that was never on the server doesn't need to go there.
        notes.values.filter { it.id !in ids && !it.isTrashed }.forEach { steps += SyncStep.Upload(it, null) }
        return steps
    }
}
