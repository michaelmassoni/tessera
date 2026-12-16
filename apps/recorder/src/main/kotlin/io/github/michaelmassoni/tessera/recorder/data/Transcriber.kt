package io.github.michaelmassoni.tessera.recorder.data

import android.content.Context
import android.net.Uri
import io.github.michaelmassoni.tessera.recorder.engine.Chunks
import io.github.michaelmassoni.tessera.recorder.engine.Resampler
import io.github.michaelmassoni.tessera.recorder.engine.Segment
import io.github.michaelmassoni.tessera.recorder.engine.Transcript

/**
 * Transcribes one recording (docs/recorder.md, "How"): decodes it, resamples it to 16 kHz and
 * hands it to [whisper] in pieces of about five minutes, cut at pauses. [progress] may be read
 * from another thread while [run] works.
 */
class Transcriber(
    private val context: Context,
    private val whisper: Whisper,
    private val threads: Int = THREADS,
) {
    @Volatile private var totalSamples = 1L

    @Volatile private var doneSamples = 0L

    @Volatile private var pieceSamples = 0

    @Volatile private var cancelled = false

    /** Percent done across the whole recording. */
    val progress: Int
        get() {
            val done = doneSamples + pieceSamples.toLong() * whisper.progress / 100
            return (done * 100 / totalSamples).toInt().coerceIn(0, 100)
        }

    fun cancel() {
        cancelled = true
        whisper.cancel()
    }

    /** The transcript of [uri] ([durationMs] long), or null if it was cancelled or failed. */
    fun run(
        uri: Uri,
        durationMs: Long,
    ): Transcript? {
        totalSamples = (durationMs * Chunks.RATE / 1000).coerceAtLeast(1)
        val segments = mutableListOf<Segment>()
        var buffer = FloatArray(Chunks.PIECE + Chunks.WINDOW)
        var length = 0
        var offset = 0L
        var resampler: Resampler? = null
        var rate = 0
        var failed = false

        fun transcribe(count: Int) {
            if (failed || count < Chunks.MIN_PIECE) return
            pieceSamples = count
            val piece = buffer.copyOf(count)
            val result = whisper.transcribe(piece, offset * 1000 / Chunks.RATE, threads)
            if (result == null) failed = true else segments += result
            pieceSamples = 0
        }

        fun append(samples: FloatArray) {
            if (length + samples.size > buffer.size) buffer = buffer.copyOf(maxOf(buffer.size * 2, length + samples.size))
            samples.copyInto(buffer, length)
            length += samples.size
            while (length >= Chunks.PIECE && !failed) {
                val cut = Chunks.cut(buffer, length)
                transcribe(cut)
                buffer.copyInto(buffer, 0, cut, length)
                length -= cut
                offset += cut
                doneSamples = offset
            }
        }

        val decoded =
            AudioDecoder.decode(
                context,
                uri,
                cancelled = { cancelled || failed },
                onRate = { r ->
                    if (r != rate) {
                        resampler?.let { append(it.flush()) }
                        rate = r
                        resampler = Resampler(r, Chunks.RATE)
                    }
                },
                onSamples = { samples, count -> append(resampler!!.process(samples, count)) },
            )
        if (!decoded || cancelled || failed) return null
        resampler?.let { append(it.flush()) }
        transcribe(length)
        if (failed || cancelled) return null
        doneSamples = totalSamples
        return Transcript(segments).cleaned()
    }

    private companion object {
        /** whisper.cpp's own advice for phones; more threads land on the slow cores. */
        const val THREADS = 4
    }
}
