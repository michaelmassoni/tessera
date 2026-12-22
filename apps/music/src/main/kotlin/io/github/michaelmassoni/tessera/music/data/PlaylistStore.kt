package io.github.michaelmassoni.tessera.music.data

import android.content.Context
import io.github.michaelmassoni.tessera.core.settings.DataFile
import io.github.michaelmassoni.tessera.music.engine.Playlist
import io.github.michaelmassoni.tessera.music.engine.Playlists
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * This phone's playlists in a file. Edits are made and written one at a time, in the order asked,
 * and outlive the screen that asked for them.
 */
class PlaylistStore(
    file: File,
) {
    private val disk = DataFile(file)
    private val writer = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + writer)

    /** The playlists once read. Touched only on [writer]. */
    private var current: List<Playlist>? = null

    /** The playlists, with every edit asked for so far. Blocking: call off the main thread. */
    fun read(): List<Playlist> = runBlocking(writer) { loaded() }

    /** Applies [change] to the playlists and saves them, in the background. */
    fun edit(change: (List<Playlist>) -> List<Playlist>) {
        scope.launch {
            val updated = change(loaded())
            current = updated
            val _ = disk.tryWrite(Playlists.encode(updated))
        }
    }

    private fun loaded() = current ?: disk.readOrNull(Playlists::decode).orEmpty().also { current = it }

    companion object {
        @Volatile private var instance: PlaylistStore? = null

        /** The one store of `playlists.json`, shared by the app and the playback service (same process). */
        fun of(context: Context): PlaylistStore =
            instance ?: synchronized(this) {
                instance ?: PlaylistStore(File(context.filesDir, "playlists.json")).also { instance = it }
            }
    }
}
