package io.github.michaelmassoni.tessera.music.data

import android.content.Context
import io.github.michaelmassoni.tessera.core.settings.DataFile
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * When each song was last played on this phone (song id to ms), for "Recently played". Written by
 * the playback service as songs start; kept in `files/plays.json`, so it's in backups.
 */
object PlayHistory {
    private val serializer = MapSerializer(Long.serializer(), Long.serializer())
    private val lock = Any()

    private fun file(context: Context) = DataFile(File(context.filesDir, "plays.json"))

    fun read(context: Context): Map<Long, Long> = synchronized(lock) { read(file(context)) }

    private fun read(file: DataFile): Map<Long, Long> = file.readOrNull { Json.decodeFromString(serializer, it) }.orEmpty()

    /** Records [songId] as played now. Blocking: call off the main thread. */
    fun played(
        context: Context,
        songId: Long,
    ) {
        if (songId <= 0) return
        synchronized(lock) {
            // The same [DataFile] reads and writes, so one that can't be read isn't written over.
            val file = file(context)
            val updated = read(file) + (songId to System.currentTimeMillis())
            val _ = file.tryWrite(Json.encodeToString(serializer, updated))
        }
    }
}
