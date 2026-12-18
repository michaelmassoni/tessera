package io.github.michaelmassoni.tessera.recorder.data

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteOrder

/**
 * Decodes a recording's audio track to mono floats (-1..1) at its own sample rate, a buffer at a
 * time, for transcription.
 */
object AudioDecoder {
    /**
     * Calls [onRate] once with the sample rate, then [onSamples] for each decoded buffer (the first
     * `count` values are valid). Stops early, returning false, when [cancelled] says so or the file
     * can't be decoded.
     */
    fun decode(
        context: Context,
        uri: Uri,
        cancelled: () -> Boolean,
        onRate: (Int) -> Unit,
        onSamples: (FloatArray, Int) -> Unit,
    ): Boolean {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            val track =
                (0 until extractor.trackCount).firstOrNull {
                    extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
                } ?: return false
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec = decoder
            decoder.configure(format, null, null, 0)
            decoder.start()

            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var floatPcm = false
            onRate(format.getInteger(MediaFormat.KEY_SAMPLE_RATE))
            var mono = FloatArray(0)
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            while (!cancelled()) {
                if (!inputDone) {
                    val index = decoder.dequeueInputBuffer(TIMEOUT_US)
                    if (index >= 0) {
                        val size = extractor.readSampleData(decoder.getInputBuffer(index)!!, 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val out = decoder.dequeueOutputBuffer(info, TIMEOUT_US)
                when {
                    out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val f = decoder.outputFormat
                        channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        floatPcm = f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                        if (f.containsKey(MediaFormat.KEY_SAMPLE_RATE)) onRate(f.getInteger(MediaFormat.KEY_SAMPLE_RATE))
                    }

                    out >= 0 -> {
                        val buffer = decoder.getOutputBuffer(out)!!.order(ByteOrder.nativeOrder())
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        val frames = info.size / ((if (floatPcm) 4 else 2) * channels)
                        if (mono.size < frames) mono = FloatArray(frames)
                        if (floatPcm) {
                            val floats = buffer.asFloatBuffer()
                            for (i in 0 until frames) {
                                var sum = 0f
                                for (c in 0 until channels) sum += floats.get()
                                mono[i] = sum / channels
                            }
                        } else {
                            val shorts = buffer.asShortBuffer()
                            for (i in 0 until frames) {
                                var sum = 0
                                for (c in 0 until channels) sum += shorts.get()
                                mono[i] = sum / (channels * 32768f)
                            }
                        }
                        decoder.releaseOutputBuffer(out, false)
                        if (frames > 0) onSamples(mono, frames)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return true
                    }
                }
            }
            return false
        } catch (_: Exception) {
            return false
        } finally {
            val _ = runCatching { codec?.stop() }
            val _ = runCatching { codec?.release() }
            extractor.release()
        }
    }

    private const val TIMEOUT_US = 10_000L
}
