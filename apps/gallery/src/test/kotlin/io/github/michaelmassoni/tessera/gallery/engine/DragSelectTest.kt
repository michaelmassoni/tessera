package io.github.michaelmassoni.tessera.gallery.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class DragSelectTest {
    private val order = listOf(10L, 11, 12, 13, 14, 15)

    @Test fun `a press alone selects or deselects that item`() {
        assertEquals(setOf(12L), DragSelect.selection(order, 12, 12, emptySet()))
        assertEquals(setOf(10L), DragSelect.selection(order, 12, 12, setOf(10, 12)))
    }

    @Test fun `dragging selects everything between, either way`() {
        assertEquals(setOf(11L, 12, 13, 14), DragSelect.selection(order, 11, 14, emptySet()))
        assertEquals(setOf(11L, 12, 13, 14), DragSelect.selection(order, 14, 11, emptySet()))
    }

    @Test fun `dragging back gives up what it passed, keeping what was selected before`() {
        val before = setOf(15L)
        assertEquals(setOf(11L, 12, 13, 15), DragSelect.selection(order, 11, 13, before))
        assertEquals(setOf(11L, 15), DragSelect.selection(order, 11, 11, before))
    }

    @Test fun `starting on a selected item deselects across the drag`() {
        assertEquals(setOf(10L, 15), DragSelect.selection(order, 12, 14, setOf(10, 12, 13, 15)))
    }

    @Test fun `an item that's gone leaves the selection alone`() {
        assertEquals(setOf(10L), DragSelect.selection(order, 99, 12, setOf(10)))
    }
}
