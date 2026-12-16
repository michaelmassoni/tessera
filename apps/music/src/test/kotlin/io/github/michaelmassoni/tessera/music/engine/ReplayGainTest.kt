package io.github.michaelmassoni.tessera.music.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplayGainTest {
    @Test
    fun `gains are read in the forms taggers write`() {
        assertEquals(-6.54f, ReplayGain.parseGain("-6.54 dB")!!, 0.001f)
        assertEquals(1.2f, ReplayGain.parseGain("+1.2dB")!!, 0.001f)
        assertEquals(-6.54f, ReplayGain.parseGain(" -6,54 dB ")!!, 0.001f)
        assertEquals(-3f, ReplayGain.parseGain("-3")!!, 0.001f)
        assertNull(ReplayGain.parseGain("loud"))
    }

    @Test
    fun `tags are found in any case`() {
        val info =
            ReplayGain.fromTags(
                listOf(
                    "replaygain_track_gain" to "-8.10 dB",
                    "REPLAYGAIN_ALBUM_GAIN" to "-7.00 dB",
                    "ReplayGain_Track_Peak" to "0.988",
                    "TITLE" to "Song",
                ),
            )
        assertEquals(ReplayGainInfo(-8.1f, -7f, 0.988f, null), info)
    }

    @Test
    fun `Opus R128 gains are moved to the ReplayGain reference`() {
        // -2560 / 256 = -10 dB against -23 LUFS: -5 dB against ReplayGain's -18 LUFS.
        val info = ReplayGain.fromTags(listOf("R128_TRACK_GAIN" to "-2560"))
        assertEquals(-5f, info.trackGain!!, 0.001f)
    }

    @Test
    fun `a ReplayGain tag wins over R128`() {
        val info = ReplayGain.fromTags(listOf("R128_TRACK_GAIN" to "0", "REPLAYGAIN_TRACK_GAIN" to "-3 dB"))
        assertEquals(-3f, info.trackGain!!, 0.001f)
    }

    @Test
    fun `broken values are dropped`() {
        val info = ReplayGain.fromTags(listOf("REPLAYGAIN_TRACK_GAIN" to "-999 dB", "REPLAYGAIN_TRACK_PEAK" to "0"))
        assertTrue(info.isEmpty)
        assertNull(info.trackPeak)
    }

    @Test
    fun `off and untagged songs are left alone`() {
        assertEquals(1f, ReplayGain.factor(ReplayGainInfo(trackGain = -6f), ReplayGainMode.Off), 0f)
        assertEquals(1f, ReplayGain.factor(ReplayGainInfo.NONE, ReplayGainMode.Track), 0f)
    }

    @Test
    fun `track and album pick their gain, album falling back to track`() {
        val info = ReplayGainInfo(trackGain = -6.0206f, albumGain = -20f)
        assertEquals(0.5f, ReplayGain.factor(info, ReplayGainMode.Track), 0.001f)
        assertEquals(0.1f, ReplayGain.factor(info, ReplayGainMode.Album), 0.001f)
        assertEquals(0.5f, ReplayGain.factor(ReplayGainInfo(trackGain = -6.0206f), ReplayGainMode.Album), 0.001f)
    }

    @Test
    fun `raising stops where the peak would clip`() {
        // +6 dB would double, but a peak of 0.8 allows only 1.25×.
        assertEquals(1.25f, ReplayGain.factor(ReplayGainInfo(trackGain = 6.0206f, trackPeak = 0.8f), ReplayGainMode.Track), 0.001f)
        // Without a peak the gain is as tagged.
        assertEquals(2f, ReplayGain.factor(ReplayGainInfo(trackGain = 6.0206f), ReplayGainMode.Track), 0.001f)
    }

    @Test
    fun `the server's values come first, the tags fill gaps`() {
        val server = ReplayGainInfo(trackGain = -5f)
        val tags = ReplayGainInfo(trackGain = -9f, albumGain = -7f, trackPeak = 0.9f)
        assertEquals(ReplayGainInfo(-5f, -7f, 0.9f, null), server.orElse(tags))
    }
}
