package io.github.michaelmassoni.tessera.recorder.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrimTest {
    @Test fun `the range stays inside the recording and at least a second long`() {
        assertEquals(2_000L to 8_000L, Trim.clamp(2_000, 8_000, 10_000))
        assertEquals(0L to 10_000L, Trim.clamp(-5, 99_000, 10_000))
        // Handles pushed together: the end makes room.
        assertEquals(5_000L to 6_000L, Trim.clamp(5_000, 5_200, 10_000))
        // The start at the very end: it backs off a second.
        assertEquals(9_000L to 10_000L, Trim.clamp(10_000, 10_000, 10_000))
        // Too short to trim: whole.
        assertEquals(0L to 800L, Trim.clamp(100, 300, 800))
    }

    @Test fun `only a range smaller than the recording changes it`() {
        assertFalse(Trim.changes(0, 10_000, 10_000))
        assertTrue(Trim.changes(1, 10_000, 10_000))
        assertTrue(Trim.changes(0, 9_999, 10_000))
    }

    @Test fun `frames starting inside the range are kept`() {
        assertFalse(Trim.keeps(999_999, 1_000, 2_000))
        assertTrue(Trim.keeps(1_000_000, 1_000, 2_000))
        assertTrue(Trim.keeps(1_999_999, 1_000, 2_000))
        assertFalse(Trim.keeps(2_000_000, 1_000, 2_000))
    }

    @Test fun `the waveform is cut to the same range, rounding the end up`() {
        val w = Waveform(ByteArray(10) { it.toByte() }) // 500 ms
        assertArrayEquals(byteArrayOf(2, 3, 4), Trim.waveform(w, 100, 230).levels)
        assertArrayEquals(ByteArray(10) { it.toByte() }, Trim.waveform(w, 0, 500).levels)
        assertEquals(0, Trim.waveform(w, 900, 1_000).size)
    }
}
