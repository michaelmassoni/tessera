package io.github.michaelmassoni.tessera.gallery.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoTrimTest {
    @Test fun `the range stays inside the video and at least a second long`() {
        assertEquals(2_000L to 8_000L, VideoTrim.clamp(2_000, 8_000, 10_000))
        assertEquals(0L to 10_000L, VideoTrim.clamp(-1, 50_000, 10_000))
        assertEquals(4_000L to 5_000L, VideoTrim.clamp(4_000, 4_100, 10_000))
        assertEquals(9_000L to 10_000L, VideoTrim.clamp(10_000, 10_000, 10_000))
        assertEquals(0L to 700L, VideoTrim.clamp(300, 600, 700))
    }

    @Test fun `only a smaller range changes the video`() {
        assertFalse(VideoTrim.changes(0, 10_000, 10_000))
        assertTrue(VideoTrim.changes(0, 9_000, 10_000))
    }

    @Test fun `the copy is named after the original`() {
        assertEquals("VID_20261122-trimmed.mp4", VideoTrim.copyName("VID_20261122.mp4"))
        assertEquals("clip.v2-trimmed.mp4", VideoTrim.copyName("clip.v2.mov"))
        assertEquals("Video-trimmed.mp4", VideoTrim.copyName(".mp4"))
    }
}
