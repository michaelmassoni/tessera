package io.github.michaelmassoni.tessera.feeds.data

import io.github.michaelmassoni.tessera.core.settings.DataFile
import io.github.michaelmassoni.tessera.feeds.engine.FeedData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/**
 * The one copy of folders, feeds and article metadata in this process, shared by the app, the
 * widget and sync. Changes apply at once to [data] and are written to `feeds.json` in order,
 * atomically (as Tasks' store).
 *
 * The file is read in the background from the start. Whoever needs [data] or [update] sooner waits
 * for it, so nobody ever sees or changes feeds that aren't loaded: on the main thread, or in a
 * coroutine, check [loaded] or call [awaitLoaded] first.
 */
class FeedStore(
    file: File,
    private val scope: CoroutineScope,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val disk = DataFile(file)
    private val changes = Any()
    private val state by lazy {
        MutableStateFlow(disk.readOrNull { json.decodeFromString(FeedData.serializer(), it) } ?: FeedData())
    }
    private val _loaded = MutableStateFlow(false)

    /** What was last written. Touched only while holding [disk]. */
    private var written: FeedData? = null

    @Volatile private var changed = false

    /** Whether [data] can be read without waiting. */
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    val data: StateFlow<FeedData> get() = state

    /** [data] from the first change made in this process on, without what was loaded. */
    val updates: Flow<FeedData> get() = data.dropWhile { !changed }

    init {
        scope.launch(Dispatchers.IO) { awaitLoaded() }
    }

    /** Waits for the file to be read, off the caller's thread. */
    suspend fun awaitLoaded() {
        withContext(Dispatchers.IO) { state }
        _loaded.value = true
    }

    /** Applies [change] and saves. Thread-safe; changes apply in the order made. */
    fun update(change: (FeedData) -> FeedData) {
        synchronized(changes) {
            val updated = change(state.value)
            if (updated == state.value) return
            changed = true
            state.value = updated
        }
        scope.launch(Dispatchers.IO) { save() }
    }

    /** Writes the latest data, unless a save asked for earlier already did. Changes don't wait for it. */
    private fun save() {
        synchronized(disk) {
            val latest = state.value
            if (latest === written) return
            // If it fails, the next change writes everything again.
            if (disk.tryWrite(json.encodeToString(FeedData.serializer(), latest))) written = latest
        }
    }
}

/** Each article's HTML, in `files/articles/<id>.html`, kept apart so the list stays small. */
class ContentStore(
    private val dir: File,
) {
    private fun file(id: String) = File(dir, "${id.filter { it.isLetterOrDigit() }}.html")

    fun read(id: String): String? =
        try {
            file(id).takeIf { it.exists() }?.readText()
        } catch (_: IOException) {
            null
        }

    fun write(
        id: String,
        html: String,
    ) {
        try {
            dir.mkdirs()
            file(id).writeText(html)
        } catch (_: IOException) {
            // Shown as the snippet instead.
        }
    }

    /** Removes the content of articles not in [keep]. */
    fun retain(keep: Set<String>) {
        val names = keep.map { file(it).name }.toSet()
        dir.listFiles()?.filter { it.name !in names }?.forEach { it.delete() }
    }

    fun clear() {
        dir.listFiles()?.forEach { it.delete() }
    }
}

/** Feed icons, in `files/icons/<feed id>`. */
class IconStore(
    private val dir: File,
) {
    fun file(feedId: String) = File(dir, feedId.filter { it.isLetterOrDigit() })

    fun has(feedId: String) = file(feedId).exists()

    fun write(
        feedId: String,
        bytes: ByteArray,
    ) {
        try {
            dir.mkdirs()
            val f = file(feedId)
            if (f.exists() && f.readBytes().contentEquals(bytes)) return
            f.writeBytes(bytes)
        } catch (_: IOException) {
            // The feed shows its initial instead.
        }
    }

    fun retain(feedIds: Set<String>) {
        val names = feedIds.map { file(it).name }.toSet()
        dir.listFiles()?.filter { it.name !in names }?.forEach { it.delete() }
    }
}
