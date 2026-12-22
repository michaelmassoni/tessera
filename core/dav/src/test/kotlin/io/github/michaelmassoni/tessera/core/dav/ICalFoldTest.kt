package io.github.michaelmassoni.tessera.core.dav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ICalFoldTest {
    @Test
    fun `characters of every size survive a fold at every offset`() {
        for (character in listOf("a", "é", "漢", "🎉", "👩‍👩‍👧")) {
            for (offset in 0..160) {
                val line = "SUMMARY:" + "a".repeat(offset) + character.repeat(3) + "b".repeat(80)
                val sent = ICal.fold(line).toByteArray()
                val received = String(sent, Charsets.UTF_8)
                assertEquals("$character at $offset", listOf(line), ICal.unfold(received))
                received.split("\r\n").forEach { assertTrue("$character at $offset", it.toByteArray().size <= 75) }
            }
        }
    }

    @Test
    fun `a short line isn't folded`() = assertEquals("SUMMARY:Party 🎉", ICal.fold("SUMMARY:Party 🎉"))

    @Test
    fun `unfolding joins spaces and tabs, and keeps the other lines apart`() {
        assertEquals(listOf("A:one two", "B:three", ""), ICal.unfold("A:one\r\n  two\nB:th\r\tree\r\n"))
        assertEquals(listOf(" first"), ICal.unfold(" first"))
    }

    @Test(timeout = 5_000)
    fun `a 2 MB photo unfolds quickly`() {
        val value = "x".repeat(2_000_000)
        assertEquals("PHOTO:$value", ICal.unfold(ICal.fold("PHOTO:$value")).single())
    }
}
