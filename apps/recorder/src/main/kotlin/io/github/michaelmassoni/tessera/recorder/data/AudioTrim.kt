package io.github.michaelmassoni.tessera.recorder.data

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import io.github.michaelmassoni.tessera.recorder.engine.Trim
import java.io.File
import java.nio.ByteBuffer

/**
 * Cuts an .m4a recording to a range without re-encoding: the AAC frames inside the range are
 * copied into a new MP4 file as they are, so it's quick and loses nothing (docs/recorder.md).
 */
internal object AudioTrim {
    /** Writes the part of [source] from [startMs] to [endMs] to [out]; false if it couldn't. */
    fun cut(
        context: Context,
        source: Uri,
        startMs: Long,
        endMs: Long,
        out: File,
    ): Boolean {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        return try {
            extractor.setDataSource(context, source, null)
            val track =
                (0 until extractor.trackCount).firstOrNull {
                    extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") ==
                        true
                }
            if (track == null) return false
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val outTrack = muxer.addTrack(format)
            muxer.start()
            extractor.seekTo(startMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val size = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else BUFFER
            val buffer = ByteBuffer.allocate(maxOf(size, BUFFER))
            val info = MediaCodec.BufferInfo()
            var first = -1L
            var written = 0
            while (true) {
                val read = extractor.readSampleData(buffer, 0)
                if (read < 0) break
                val time = extractor.sampleTime
                if (time >= endMs * 1000) break
                if (Trim.keeps(time, startMs, endMs)) {
                    if (first < 0) first = time
                    val sync = extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
                    info.set(0, read, time - first, if (sync) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                    muxer.writeSampleData(outTrack, buffer, info)
                    written++
                }
                extractor.advance()
            }
            muxer.stop()
            written > 0
        } catch (_: Exception) {
            false
        } finally {
            val _ = runCatching { muxer?.release() }
            extractor.release()
        }
    }

    private const val BUFFER = 256 * 1024
}
