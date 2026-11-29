package io.github.michaelmassoni.tessera.core.player

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis

/**
 * Where the item playing is. Kept apart from the rest of the player's state, so the regular
 * sampling only redraws what shows the position.
 */
data class Progress(
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    /** Whether the position was moving when sampled, and when that was ([SystemClock.elapsedRealtime]). */
    val playing: Boolean = false,
    val sampledAt: Long = 0,
    /** The playback speed: the position moves this many times faster than the clock. */
    val speed: Float = 1f,
) {
    val fraction: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    /** Where playback is at [now], carried on from the sample while playing, so the seek bar moves smoothly between samples. */
    fun at(now: Long): Progress {
        if (!playing || sampledAt <= 0 || now <= sampledAt) return this
        val moved = positionMs + ((now - sampledAt) * speed).toLong()
        return copy(positionMs = if (durationMs > 0) moved.coerceAtMost(durationMs) else moved, sampledAt = now)
    }
}

/**
 * [progress], moved on every frame while playing. The player is sampled a few times a second;
 * between samples the position is carried on from the last one, so the seek bar glides instead of
 * jumping. (A sample without [Progress.playing] and [Progress.sampledAt] just stays put.)
 */
@Composable
fun rememberSmoothProgress(progress: () -> Progress): () -> Progress {
    val frame = remember { mutableLongStateOf(0L) }
    val playing = progress().playing
    LaunchedEffect(playing) {
        while (playing) withFrameMillis { frame.longValue = SystemClock.elapsedRealtime() }
    }
    return remember(progress) {
        {
            frame.longValue // read, so whoever shows the position follows every frame
            progress().at(SystemClock.elapsedRealtime())
        }
    }
}
