package io.github.michaelmassoni.tessera.notes.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImagesTest {
    @Test fun `big images are scaled down to the longest side, small ones kept`() {
        assertEquals(2048 to 1536, Images.storedSize(4000, 3000))
        assertEquals(1536 to 2048, Images.storedSize(3000, 4000))
        assertEquals(800 to 600, Images.storedSize(800, 600))
        assertEquals(2048 to 1, Images.storedSize(10_000, 2))
    }

    @Test fun `files no note uses are unused, trashed notes still count`() {
        val notes =
            listOf(
                Note("a", images = listOf("1.jpg", "2.jpg")),
                Note("b", images = listOf("3.png"), trashedAt = 5),
            )
        assertEquals(setOf("4.jpg"), Images.unused(listOf("1.jpg", "2.jpg", "3.png", "4.jpg"), notes))
    }

    @Test fun `a note with only images isn't blank`() {
        assertTrue(Note("a").isBlank)
        assertFalse(Note("a", images = listOf("1.jpg")).isBlank)
    }
}
