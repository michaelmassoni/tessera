package io.github.michaelmassoni.tessera.music.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** One queued track, with enough to show and play it without the library. */
@Serializable
data class SavedItem(
    val id: String,
    val uri: String,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val albumId: Long = 0,
    /** A server song's cover art id. */
    val art: String? = null,
    /** A server song's ReplayGain, which the server measured (local songs' come from their tags). */
    val gain: ReplayGainInfo? = null,
)

/** The queue and where playback was, kept across the app being closed. */
@Serializable
data class SavedQueue(
    val items: List<SavedItem>,
    val index: Int = 0,
    val positionMs: Long = 0,
    val shuffle: Boolean = false,
    val repeatMode: Int = 0,
    /** With shuffle on: the queue's order before shuffling (song ids), to put back when it's turned off. */
    val unshuffled: List<String>? = null,
    /** Where the queue came from. */
    val from: PlayingFrom? = null,
    /** Which saved queue this is, for [SavedPosition]; 0 in one saved before 1.0.3. */
    val id: Long = 0,
) {
    /** Index and position made safe for [items] (an empty queue is never saved). */
    fun clamped(): SavedQueue = copy(index = index.coerceIn(0, (items.size - 1).coerceAtLeast(0)), positionMs = positionMs.coerceAtLeast(0))

    /** The queue at [position], or null if that's for another queue. */
    fun at(position: SavedPosition): SavedQueue? =
        if (position.queue == id) copy(index = position.index, positionMs = position.positionMs).clamped() else null

    fun encode(): String = json.encodeToString(serializer(), this)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun decode(text: String): SavedQueue? =
            try {
                json.decodeFromString(serializer(), text).takeIf { it.items.isNotEmpty() }?.clamped()
            } catch (_: SerializationException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
    }
}

/** The song and position reached in the [SavedQueue] whose id is [queue], saved apart as it changes all the time. */
@Serializable
data class SavedPosition(
    val queue: Long,
    val index: Int,
    val positionMs: Long,
) {
    fun encode(): String = Json.encodeToString(serializer(), this)

    companion object {
        fun decode(text: String): SavedPosition? =
            try {
                Json.decodeFromString(serializer(), text)
            } catch (_: IllegalArgumentException) {
                null
            }
    }
}
