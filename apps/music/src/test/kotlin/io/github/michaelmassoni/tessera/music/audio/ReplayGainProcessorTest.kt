package io.github.michaelmassoni.tessera.music.audio

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Timeline
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.media3.exoplayer.source.SinglePeriodTimeline
import io.github.michaelmassoni.tessera.music.engine.ReplayGainInfo
import io.github.michaelmassoni.tessera.music.engine.ReplayGainMode
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ReplayGainProcessorTest {
    // Songs the timeline doesn't know get their tags only.
    private val first = Any()
    private val second = Any()

    private fun processor(
        encoding: Int,
        fromItem: ReplayGainInfo? = null,
    ) = ReplayGainProcessor { fromItem }.apply {
        configure(AudioFormat(44_100, 1, encoding))
        mode = ReplayGainMode.Track
    }

    private fun ReplayGainProcessor.startItem(
        uid: Any,
        timeline: Timeline = Timeline.EMPTY,
    ) = flush(
        StreamMetadata
            .Builder()
            .setTimeline(timeline)
            .setPeriodUid(uid)
            .build(),
    )

    private fun ReplayGainProcessor.shorts(vararg samples: Short): ShortArray {
        val input = ByteBuffer.allocateDirect(samples.size * 2).order(ByteOrder.nativeOrder())
        samples.forEach(input::putShort)
        input.flip()
        queueInput(input)
        val output = getOutput()
        return ShortArray(output.remaining() / 2) { output.getShort() }
    }

    @Test
    fun `the gain changes with the item`() {
        val p = processor(C.ENCODING_PCM_16BIT)
        p.noteTags(first, ReplayGainInfo(trackGain = -6.0206f))
        p.noteTags(second, ReplayGainInfo(trackGain = 0f))
        p.startItem(first)
        assertArrayEquals(shortArrayOf(500, -500), p.shorts(1000, -1000))
        p.startItem(second)
        assertArrayEquals(shortArrayOf(1000, -1000), p.shorts(1000, -1000))
    }

    @Test
    fun `raised samples are clamped, not wrapped`() {
        val p = processor(C.ENCODING_PCM_16BIT)
        p.noteTags(first, ReplayGainInfo(trackGain = 12f))
        p.startItem(first)
        assertArrayEquals(shortArrayOf(Short.MAX_VALUE, Short.MIN_VALUE), p.shorts(30_000, -30_000))
    }

    @Test
    fun `the item's own values win over the tags`() {
        val p = processor(C.ENCODING_PCM_16BIT, fromItem = ReplayGainInfo(trackGain = -6.0206f))
        val timeline = SinglePeriodTimeline(1_000_000, true, false, false, null, MediaItem.Builder().setMediaId("1").build())
        val uid = timeline.getUidOfPeriod(0)
        p.noteTags(uid, ReplayGainInfo(trackGain = 0f))
        p.startItem(uid, timeline)
        assertArrayEquals(shortArrayOf(500), p.shorts(1000))
    }

    @Test
    fun `turning it off applies to the song playing`() {
        val p = processor(C.ENCODING_PCM_16BIT)
        p.noteTags(first, ReplayGainInfo(trackGain = -6.0206f))
        p.startItem(first)
        p.mode = ReplayGainMode.Off
        assertArrayEquals(shortArrayOf(1000), p.shorts(1000))
    }

    @Test
    fun `a seek within the song keeps its gain`() {
        val p = processor(C.ENCODING_PCM_16BIT)
        p.noteTags(first, ReplayGainInfo(trackGain = -6.0206f))
        p.startItem(first)
        p.flush(StreamMetadata.DEFAULT)
        assertArrayEquals(shortArrayOf(500), p.shorts(1000))
    }

    @Test
    fun `float audio is scaled`() {
        val p = processor(C.ENCODING_PCM_FLOAT)
        p.noteTags(first, ReplayGainInfo(trackGain = -6.0206f))
        p.startItem(first)
        val input = ByteBuffer.allocateDirect(8).order(ByteOrder.nativeOrder())
        input.putFloat(0.8f).putFloat(-0.4f).flip()
        p.queueInput(input)
        val output = p.getOutput()
        assertEquals(0.4f, output.getFloat(), 0.001f)
        assertEquals(-0.2f, output.getFloat(), 0.001f)
    }

    @Test
    fun `other encodings pass through untouched`() {
        val p = ReplayGainProcessor { null }
        p.configure(AudioFormat(44_100, 2, C.ENCODING_PCM_24BIT))
        assertEquals(false, p.isActive)
    }
}
