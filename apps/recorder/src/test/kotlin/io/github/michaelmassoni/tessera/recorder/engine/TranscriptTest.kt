package io.github.michaelmassoni.tessera.recorder.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptTest {
    private val t =
        Transcript(
            listOf(
                Segment(0, 2_000, " Hello there."),
                Segment(2_000, 4_000, " This is a café test."),
                Segment(7_000, 9_000, " After a pause."),
            ),
        )

    @Test fun `encodes and decodes the same segments`() {
        assertEquals(t, Transcript.decode(t.encode()))
    }

    @Test fun `tabs and line breaks in text can't break the format`() {
        val odd = Transcript(listOf(Segment(0, 1, "a\tb\nc")))
        assertEquals(listOf(Segment(0, 1, "a b c")), Transcript.decode(odd.encode()).segments)
    }

    @Test fun `decoding skips lines that don't parse and keeps text with tabs`() {
        val text = "garbage\n100\t50\ttoo early end\nx\t1\t2\n10\t20\tone\ttwo\n"
        assertEquals(
            listOf(Segment(100, 100, "too early end"), Segment(10, 20, "one\ttwo")),
            Transcript.decode(text).segments,
        )
    }

    @Test fun `plain text starts a paragraph after a long pause`() {
        assertEquals("Hello there. This is a café test.\n\nAfter a pause.", t.text())
    }

    @Test fun `the segment playing is the last one started`() {
        assertEquals(-1, Transcript(listOf(Segment(500, 900, "x"))).indexAt(0))
        assertEquals(0, t.indexAt(0))
        assertEquals(1, t.indexAt(2_000))
        assertEquals(1, t.indexAt(6_000))
        assertEquals(2, t.indexAt(60_000))
    }

    @Test fun `search ignores case and accents and finds phrases across words`() {
        val all = "Hello there. This is a café test. After a pause."
        assertEquals(all, t.snippet("CAFE"))
        assertEquals("Hello there. This is a café test. After…", t.snippet("there. this"))
        assertNull(t.snippet("missing"))
        assertNull(t.snippet("   "))
    }

    @Test fun `snippets of long transcripts are cut with ellipses`() {
        val words = (1..40).joinToString(" ") { "w$it" }
        val long = Transcript(listOf(Segment(0, 1, words)))
        assertEquals("…w14 w15 w16 w17 w18 w19 w20 w21 w22 w23 w24 w25 w26…", long.snippet("w20"))
    }

    @Test fun `cleaning drops sounds that aren't speech`() {
        val raw =
            Transcript(
                listOf(
                    Segment(0, 1, " [BLANK_AUDIO]"),
                    Segment(1, 2, " (music playing)"),
                    Segment(2, 3, " *laughs*"),
                    Segment(3, 4, "  "),
                    Segment(4, 5, " Words (and an aside)."),
                ),
            )
        assertEquals(listOf(Segment(4, 5, " Words (and an aside).")), raw.cleaned().segments)
        assertTrue(Transcript(listOf(Segment(0, 1, " "))).isEmpty)
        assertFalse(t.isEmpty)
    }

    @Test fun `trimming keeps what overlaps the range, clipped and shifted to start at zero`() {
        assertEquals(
            listOf(
                Segment(0, 1_000, " Hello there."),
                Segment(1_000, 3_000, " This is a café test."),
                Segment(6_000, 7_000, " After a pause."),
            ),
            t.trim(1_000, 8_000).segments,
        )
        assertEquals(emptyList<Segment>(), t.trim(4_000, 7_000).segments)
    }
}
