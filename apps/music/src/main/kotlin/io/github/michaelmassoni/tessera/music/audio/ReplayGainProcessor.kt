package io.github.michaelmassoni.tessera.music.audio

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import io.github.michaelmassoni.tessera.music.engine.ReplayGain
import io.github.michaelmassoni.tessera.music.engine.ReplayGainInfo
import io.github.michaelmassoni.tessera.music.engine.ReplayGainMode
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/**
 * Applies ReplayGain in ExoPlayer's audio sink (docs/music.md, Equalizer and ReplayGain). The sink
 * flushes its processors as each queue item's audio starts, saying which item it is, so the gain
 * changes with the item's first sample, gapless songs included.
 *
 * A song's values come from its media item (a server's, see [fromItem]) and its file's tags, which
 * [TagReadingAudioRenderer] notes with [noteTags] just before the song's audio reaches the sink.
 */
@OptIn(UnstableApi::class)
class ReplayGainProcessor(
    private val fromItem: (Timeline.Window) -> ReplayGainInfo?,
) : BaseAudioProcessor() {
    /** Set from the main thread; read for every buffer, so a change applies to the song playing. */
    @Volatile var mode: ReplayGainMode = ReplayGainMode.Off

    private var current = ReplayGainInfo.NONE

    // Tags by queue item (period uid), noted and read on the playback thread; a few are enough.
    private val tags =
        object : LinkedHashMap<Any, ReplayGainInfo>() {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Any, ReplayGainInfo>) = size > KEPT
        }

    @Synchronized
    fun noteTags(
        periodUid: Any,
        info: ReplayGainInfo,
    ) {
        tags[periodUid] = info
    }

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat =
        when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT -> inputAudioFormat

            // Anything else (passthrough, 24-bit) plays untouched.
            else -> AudioFormat.NOT_SET
        }

    override fun onFlush(streamMetadata: StreamMetadata) {
        // A flush without an item (a seek in the same song) keeps the song's values.
        val uid = streamMetadata.periodUid ?: return
        current = valuesFor(streamMetadata.timeline, uid)
    }

    @Synchronized
    private fun valuesFor(
        timeline: Timeline,
        periodUid: Any,
    ): ReplayGainInfo {
        val fromTags = tags[periodUid]
        if (timeline.getIndexOfPeriod(periodUid) == C.INDEX_UNSET) return fromTags ?: ReplayGainInfo.NONE
        val window = timeline.getWindow(timeline.getPeriodByUid(periodUid, Timeline.Period()).windowIndex, Timeline.Window())
        return (fromItem(window) ?: ReplayGainInfo.NONE).orElse(fromTags)
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val output = replaceOutputBuffer(size)
        val gain = ReplayGain.factor(current, mode)
        when {
            gain == 1f -> {
                output.put(inputBuffer)
            }

            inputAudioFormat.encoding == C.ENCODING_PCM_16BIT -> {
                while (inputBuffer.hasRemaining()) {
                    val sample = (inputBuffer.getShort() * gain).roundToInt()
                    output.putShort(sample.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
                }
            }

            else -> {
                while (inputBuffer.hasRemaining()) output.putFloat((inputBuffer.getFloat() * gain).coerceIn(-1f, 1f))
            }
        }
        output.flip()
    }

    override fun onReset() {
        current = ReplayGainInfo.NONE
        synchronized(this) { tags.clear() }
    }

    private companion object {
        const val KEPT = 8
    }
}
