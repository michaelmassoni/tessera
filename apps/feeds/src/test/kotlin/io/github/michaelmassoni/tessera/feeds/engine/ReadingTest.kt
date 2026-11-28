package io.github.michaelmassoni.tessera.feeds.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class ReadingTest {
    @Test fun `swipes follow the list's order, less removed articles`() {
        assertEquals(listOf("a", "c"), Reading.pages("a", listOf("a", "b", "c"), setOf("a", "c")))
    }

    @Test fun `an article from outside the list is read on its own`() {
        assertEquals(listOf("z"), Reading.pages("z", listOf("a", "b"), setOf("a", "b", "z")))
        assertEquals(listOf("a"), Reading.pages("a", emptyList(), setOf("a")))
    }
}
