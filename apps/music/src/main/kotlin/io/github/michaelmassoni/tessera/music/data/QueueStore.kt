package io.github.michaelmassoni.tessera.music.data

import android.content.Context
import io.github.michaelmassoni.tessera.music.engine.SavedPosition
import io.github.michaelmassoni.tessera.music.engine.SavedQueue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import kotlin.random.Random

/**
 * The play queue in `queue.json`, and where playback is in `queue-position.json`, which is small
 * enough to write every few seconds. Everything is encoded and written on one background thread, in
 * the order asked. A position names the queue it's for, so one left from another queue is ignored.
 */
class QueueStore(
    dir: File,
) {
    private val queueFile = File(dir, "queue.json")
    private val positionFile = File(dir, "queue-position.json")
    private val writer = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + writer)

    /** The id of the queue in [queueFile], or null if it isn't known. Touched only on [writer]. */
    private var current: Long? = null

    /** Saves the queue with its position; null (an empty queue) removes it. */
    fun save(queue: SavedQueue?) {
        scope.launch { write(queue) }
    }

    /** Saves only the song and position in the queue last saved or loaded. */
    fun savePosition(
        index: Int,
        positionMs: Long,
    ) {
        scope.launch {
            val queue = current ?: return@launch
            positionFile.replaceText(SavedPosition(queue, index, positionMs).encode())
        }
    }

    /** The saved queue, after any save still waiting. Blocking. */
    fun load(): SavedQueue? =
        runBlocking(writer) {
            val saved = read(queueFile)?.let(SavedQueue::decode)
            when {
                saved == null -> {
                    current = null
                    null
                }

                // Saved before 1.0.3, with the position only in it: written again with an id.
                saved.id == 0L -> {
                    saved.also(::save)
                }

                else -> {
                    current = saved.id
                    read(positionFile)?.let(SavedPosition::decode)?.let(saved::at) ?: saved
                }
            }
        }

    /** Waits for the saves asked for so far, but not for long: the service calls it as it ends. */
    fun flush() {
        runBlocking { withTimeoutOrNull(FLUSH_MS) { scope.launch { }.join() } }
    }

    private fun write(queue: SavedQueue?) {
        // Until the queue is written, no position can be for it.
        current = null
        if (queue == null) {
            queueFile.delete()
            positionFile.delete()
        } else {
            val id = Random.nextLong(1, Long.MAX_VALUE)
            if (queueFile.replaceText(queue.copy(id = id).encode())) current = id
        }
    }

    private fun read(file: File): String? =
        try {
            if (file.exists()) file.readText() else null
        } catch (_: IOException) {
            null
        }

    companion object {
        private const val FLUSH_MS = 1_000L

        @Volatile private var instance: QueueStore? = null

        /** The one store, so a service starting again reads what the last one saved. */
        fun of(context: Context): QueueStore =
            instance ?: synchronized(this) {
                instance ?: QueueStore(context.filesDir).also { instance = it }
            }
    }
}
