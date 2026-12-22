package io.github.michaelmassoni.tessera.podcasts.data

import io.github.michaelmassoni.tessera.core.settings.DataFile
import io.github.michaelmassoni.tessera.podcasts.engine.Episode
import io.github.michaelmassoni.tessera.podcasts.engine.FeedContent
import io.github.michaelmassoni.tessera.podcasts.engine.Library
import io.github.michaelmassoni.tessera.podcasts.engine.Show
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File

/** A show being looked at that isn't in the library (from Search). Kept in memory only. */
data class Preview(
    val show: Show,
    val content: FeedContent,
)

/**
 * The one copy of the podcasts in this process, shared by the app, the player and background work.
 *
 * - [library]: shows, the person's episode states, Up Next, speed (`files/library.json`).
 * - [episodes]: each library show's episodes (`files/feeds/<show>.json`), loaded in the background
 *   at start ([loaded] turns true).
 * - Show notes (`files/notes/<show>.json`) are read when asked for.
 */
class PodcastStore(
    dir: File,
    private val scope: CoroutineScope,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val changes = Any()
    private val libraryFile = DataFile(File(dir, "library.json"))
    private val feedsDir = File(dir, "feeds")
    private val notesDir = File(dir, "notes")

    private val _library =
        MutableStateFlow(libraryFile.readOrNull { json.decodeFromString(Library.serializer(), it) } ?: Library())
    val library: StateFlow<Library> = _library.asStateFlow()

    /** What was last written. Touched only while holding [libraryFile]. */
    private var written: Library? = null

    private val _episodes = MutableStateFlow<Map<String, List<Episode>>>(emptyMap())
    val episodes: StateFlow<Map<String, List<Episode>>> = _episodes.asStateFlow()

    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    private val _previews = MutableStateFlow<Map<String, Preview>>(emptyMap())
    val previews: StateFlow<Map<String, Preview>> = _previews.asStateFlow()

    private val episodeList = ListSerializer(Episode.serializer())
    private val notesMap = MapSerializer(String.serializer(), String.serializer())

    init {
        scope.launch(Dispatchers.IO) {
            val loaded =
                _library.value.shows.associate { show ->
                    show.id to feedFile(show.id).readOrNull { json.decodeFromString(episodeList, it) }.orEmpty()
                }
            // Anything saved meanwhile (a refresh) is newer than the files just read.
            _episodes.update { saved -> loaded + saved }
            _loaded.value = true
        }
    }

    /** Applies [change] to the library and saves it. Thread-safe; changes apply in the order made. */
    fun update(change: (Library) -> Library) {
        synchronized(changes) {
            val updated = change(_library.value)
            if (updated == _library.value) return
            _library.value = updated
        }
        scope.launch(Dispatchers.IO) { saveLibrary() }
    }

    /** Writes the latest library, unless a save asked for earlier already did. Changes don't wait for it. */
    private fun saveLibrary() {
        synchronized(libraryFile) {
            val latest = _library.value
            if (latest === written) return
            // If it fails, the next change writes everything again.
            if (libraryFile.tryWrite(json.encodeToString(Library.serializer(), latest))) written = latest
        }
    }

    /** Every episode the store knows, library and previews, by id. */
    fun episode(id: String): Episode? {
        val showId = id.substringBefore(':')
        return (_episodes.value[showId] ?: _previews.value[showId]?.content?.episodes)?.firstOrNull { it.id == id }
    }

    fun episodesOf(showId: String): List<Episode> =
        _episodes.value[showId] ?: _previews.value[showId]
            ?.content
            ?.episodes
            .orEmpty()

    /** Saves a library show's episodes and notes. Blocking: call off the main thread. */
    fun saveFeed(
        showId: String,
        content: FeedContent,
    ) {
        _episodes.update { it + (showId to content.episodes) }
        // Not synced to disk: every show is written at each refresh, and the next one fetches them again.
        val _ = feedFile(showId).tryWrite(json.encodeToString(episodeList, content.episodes), sync = false)
        val _ = notesFile(showId).tryWrite(json.encodeToString(notesMap, content.notes), sync = false)
    }

    private fun feedFile(showId: String) = DataFile(File(feedsDir, "$showId.json"))

    private fun notesFile(showId: String) = DataFile(File(notesDir, "$showId.json"))

    /** A show's notes by episode id. Blocking. */
    fun notes(showId: String): Map<String, String> =
        _previews.value[showId]?.content?.notes ?: notesFile(showId).readOrNull { json.decodeFromString(notesMap, it) }.orEmpty()

    fun forgetFeed(showId: String) {
        _episodes.update { it - showId }
        feedFile(showId).delete()
        notesFile(showId).delete()
    }

    fun putPreview(preview: Preview) = _previews.update { it + (preview.show.id to preview) }

    fun dropPreview(showId: String) = _previews.update { it - showId }
}
