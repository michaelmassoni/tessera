package io.github.michaelmassoni.tessera.journal.data

import io.github.michaelmassoni.tessera.core.settings.DataFile
import io.github.michaelmassoni.tessera.core.settings.NewerDataException
import io.github.michaelmassoni.tessera.journal.engine.Entry
import io.github.michaelmassoni.tessera.journal.engine.OldMood
import io.github.michaelmassoni.tessera.journal.engine.Photos
import io.github.michaelmassoni.tessera.journal.engine.Sealer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.time.LocalDate
import java.util.Base64
import java.util.UUID

/** Seals the journal's key with one that stays on this phone (the Keystore; something simpler in tests). */
interface KeySeal {
    fun seal(secret: String): String

    /** Null if it can't be opened: the phone's key is gone. */
    fun open(sealed: String): String?
}

/** What the journal holds, once read. */
sealed interface JournalState {
    data object Loading : JournalState

    data class Ready(
        val entries: Map<LocalDate, Entry>,
    ) : JournalState

    /** There are pages, but their key is gone. Every file is kept, and nothing is written until a restore. */
    data object Unreadable : JournalState
}

/**
 * The pages and photos, encrypted, in [dir] (docs/journal.md, Data and engine): `key`,
 * `entries/<date>` and `photos/<name>`. It belongs in `no_backup/`, since a copy couldn't be opened
 * anywhere else; backups get [exportTo]'s portable copy. Everything here blocks: call it off the main
 * thread.
 */
class JournalStore(
    private val dir: File,
    private val phone: KeySeal,
    private val now: () -> Long = System::currentTimeMillis,
    /** The app's questions, to find them in the text of pages from before 0.4.0. */
    private val questions: () -> Set<String> = { emptySet() },
) {
    private val _state = MutableStateFlow<JournalState>(JournalState.Loading)
    val state: StateFlow<JournalState> = _state.asStateFlow()

    private var sealer: Sealer? = null
    private val known by lazy { questions() }
    private val files = mutableMapOf<LocalDate, DataFile>()

    private val keyFile get() = File(dir, "key")
    private val entries get() = File(dir, "entries")
    private val photos get() = File(dir, "photos")

    /** Where a restore is built, and where the old journal is until the new one is in place. */
    private val incoming = File(dir.path + ".new")
    private val outgoing = File(dir.path + ".old")

    @Synchronized
    fun load() {
        if (_state.value is JournalState.Ready) return
        finishSwap()
        val pages = dates()
        if (keyFile.exists()) {
            sealer = openKey()
        }
        if (sealer == null && (keyFile.exists() || pages.isNotEmpty())) {
            _state.value = JournalState.Unreadable
            return
        }
        val read = pages.mapNotNull { date -> file(date).readOrNull { decode(date, it) } }
        _state.value = JournalState.Ready(read.associateBy { it.date })
        prune(read)
    }

    /** Whether [date] has a page. Works without opening any, so the reminder can ask. */
    fun hasPage(date: LocalDate): Boolean = File(entries, date.toString()).exists()

    /** The days with a page. Like [hasPage], it opens none. */
    fun written(): List<LocalDate> = dates()

    /**
     * Applies [change] to [date]'s page (an empty one if it has none) and saves it; a page left empty
     * is deleted. @return false if it couldn't be saved, and then nothing has changed.
     */
    @Synchronized
    fun update(
        date: LocalDate,
        change: (Entry) -> Entry,
    ): Boolean {
        if (_state.value == JournalState.Loading) load()
        val all = (_state.value as? JournalState.Ready)?.entries ?: return false
        val before = all[date]
        val after = change(before ?: Entry(date, created = now()))
        if (after == before) return true
        return saving {
            if (after.isEmpty) {
                if (before != null) file(date).delete()
                _state.value = JournalState.Ready(all - date)
            } else {
                val stamped = after.copy(date = date, modified = now())
                write(file(date), sealer(), stamped)
                _state.value = JournalState.Ready(all + (date to stamped))
            }
        }
    }

    /** Keeps a photo (JPEG, or PNG if [png]). @return its name, or null if it couldn't be saved. */
    @Synchronized
    fun addPhoto(
        bytes: ByteArray,
        png: Boolean,
    ): String? {
        if (_state.value == JournalState.Loading) load()
        if (_state.value !is JournalState.Ready) return null
        val name = UUID.randomUUID().toString() + if (png) ".png" else ".jpg"
        return name.takeIf { saving { writePhoto(photos, sealer(), name, bytes) } }
    }

    /** The photo's bytes, or null if it's gone or damaged. */
    fun photo(name: String): ByteArray? {
        val sealer = synchronized(this) { sealer } ?: return null
        return try {
            File(photos, name).takeIf { Photos.isName(name) && it.exists() }?.let { sealer.open(name, it.readBytes()) }
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    // ---- Backups ----

    /** Writes the pages and photos unencrypted into [to], for a Tessera backup. */
    @Synchronized
    fun exportTo(to: File) {
        if (_state.value == JournalState.Loading) load()
        val all = (_state.value as? JournalState.Ready)?.entries ?: throw IOException("The journal can't be opened")
        val pages = File(to, "entries").apply { mkdirs() }
        val pictures = File(to, "photos").apply { mkdirs() }
        // Says there's a journal in the backup, even an empty one.
        File(to, MARKER).writeText(VERSION.toString())
        all.values.forEach { entry ->
            File(pages, entry.date.toString()).writeText(encode(entry))
            entry.photos.forEach { name -> photo(name)?.let { File(pictures, name).writeBytes(it) } }
        }
    }

    /** Replaces the journal with [exportTo]'s copy in [from]. One without a journal leaves this one alone. */
    @Synchronized
    fun importFrom(from: File) {
        if (!File(from, MARKER).isFile) return
        finishSwap()
        val key = Sealer.newKey()
        val sealer = Sealer(key)
        val pages =
            File(from, "entries").listFiles().orEmpty().mapNotNull { file ->
                dateOf(file.name)?.let { parse(it, file.readText()) }
            }
        val next = File(incoming, "entries").apply { mkdirs() }
        DataFile(File(incoming, "key")).write(phone.seal(key.base64()))
        pages.forEach { write(DataFile(File(next, it.date.toString())), sealer, it) }
        File(from, "photos").listFiles().orEmpty().filter { Photos.isName(it.name) }.forEach {
            writePhoto(File(incoming, "photos"), sealer, it.name, it.readBytes())
        }
        if (dir.exists() && !dir.renameTo(outgoing)) throw IOException("Couldn't replace the journal")
        if (!incoming.renameTo(dir)) {
            outgoing.renameTo(dir)
            throw IOException("Couldn't replace the journal")
        }
        outgoing.deleteRecursively()
        files.clear()
        this.sealer = sealer
        _state.value = JournalState.Ready(pages.associateBy { it.date })
    }

    /** Tidies up after a restore that was cut off: the old journal counts until the new one is in place. */
    private fun finishSwap() {
        incoming.deleteRecursively()
        if (outgoing.exists()) {
            if (dir.exists()) outgoing.deleteRecursively() else outgoing.renameTo(dir)
        }
    }

    // ---- Files ----

    /** The key, made on first use. */
    private fun sealer(): Sealer =
        sealer ?: Sealer.newKey().let { key ->
            DataFile(keyFile).write(phone.seal(key.base64()))
            Sealer(key).also { sealer = it }
        }

    /** Null if the phone can't open it. */
    private fun openKey(): Sealer? =
        try {
            phone.open(keyFile.readText())?.let { Sealer(Base64.getDecoder().decode(it)) }
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: ProviderException) {
            null
        }

    private fun file(date: LocalDate) = files.getOrPut(date) { DataFile(File(entries, date.toString())) }

    /** The dates with a page. Files set aside or half written have longer names. */
    private fun dates(): List<LocalDate> = entries.list().orEmpty().mapNotNull(::dateOf)

    private fun dateOf(name: String): LocalDate? =
        if (name.length ==
            DATE_LENGTH
        ) {
            runCatching { LocalDate.parse(name) }.getOrNull()
        } else {
            null
        }

    private fun write(
        file: DataFile,
        sealer: Sealer,
        entry: Entry,
    ) = file.write(sealer.seal(entry.date.toString(), encode(entry).toByteArray()).base64())

    private fun decode(
        date: LocalDate,
        text: String,
    ): Entry = parse(date, sealer().open(date.toString(), Base64.getDecoder().decode(text)).decodeToString())

    private fun writePhoto(
        folder: File,
        sealer: Sealer,
        name: String,
        bytes: ByteArray,
    ) {
        folder.mkdirs()
        val temp = File(folder, "$name$TEMP")
        try {
            FileOutputStream(temp).use {
                it.write(sealer.seal(name, bytes))
                it.fd.sync()
            }
            if (!temp.renameTo(File(folder, name))) throw IOException("Couldn't save $name")
        } finally {
            temp.delete()
        }
    }

    /** Deletes photos no page uses, unless a page that can't be read might still name them. */
    private fun prune(read: List<Entry>) {
        val names = entries.list().orEmpty()
        if (read.size != names.count { dateOf(it) != null } || names.any { DataFile.UNREADABLE in it }) return
        val used = read.flatMapTo(HashSet()) { it.photos }
        photos
            .listFiles()
            .orEmpty()
            .filter { it.name !in used }
            .forEach { it.delete() }
    }

    private fun saving(block: () -> Unit): Boolean =
        try {
            block()
            true
        } catch (_: IOException) {
            false
        } catch (_: GeneralSecurityException) {
            false
        } catch (_: ProviderException) {
            false
        }

    private fun encode(entry: Entry): String =
        json.encodeToString(
            Page(
                VERSION,
                entry.text,
                photos = entry.photos,
                created = entry.created,
                modified = entry.modified,
                question = entry.question,
                highlight = entry.highlight,
            ),
        )

    private fun parse(
        date: LocalDate,
        text: String,
    ): Entry {
        val page = json.decodeFromString<Page>(text)
        if (page.version > VERSION) throw NewerDataException(date.toString())
        val entry = OldMood.keep(Entry(date, page.text, page.photos, page.created, page.modified, highlight = page.highlight), page.mood)
        return if (page.question == IN_TEXT) entry.splitQuestion(known) else entry.copy(question = page.question)
    }

    @Serializable
    private data class Page(
        val version: Int,
        val text: String,
        /** Only read, from pages before 0.3.0 ([OldMood]). */
        val mood: Int? = null,
        val photos: List<String> = emptyList(),
        val created: Long = 0,
        val modified: Long = 0,
        /** Missing in pages from before 0.4.0, which have it in the text. */
        val question: String? = IN_TEXT,
        val highlight: String = "",
    )

    private companion object {
        const val VERSION = 1
        const val IN_TEXT = ""
        const val MARKER = "journal"
        const val TEMP = ".tmp"
        const val DATE_LENGTH = 10
        val json =
            Json {
                ignoreUnknownKeys = true
                encodeDefaults = true
            }

        fun ByteArray.base64(): String = Base64.getEncoder().encodeToString(this)
    }
}
