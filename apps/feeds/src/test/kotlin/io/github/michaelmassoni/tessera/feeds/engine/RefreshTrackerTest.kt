package io.github.michaelmassoni.tessera.feeds.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RefreshTrackerTest {
    @Test fun `new articles are the ids that weren't there before`() {
        val tracker = RefreshTracker()
        tracker.start(setOf("a", "b"), asked = true)
        val result = tracker.finish(setOf("c", "d", "a"), at = 5)
        assertEquals(Refreshed(setOf("c", "d"), asked = true, at = 5), result)
    }

    @Test fun `nothing new is an empty set`() {
        val tracker = RefreshTracker()
        tracker.start(setOf("a"), asked = true)
        assertEquals(emptySet<String>(), tracker.finish(setOf("a"), at = 1)?.newIds)
    }

    @Test fun `finishing without a start gives nothing`() {
        val tracker = RefreshTracker()
        assertNull(tracker.finish(setOf("a"), at = 1))
        tracker.start(emptySet(), asked = false)
        tracker.finish(setOf("a"), at = 1)
        assertNull(tracker.finish(setOf("a", "b"), at = 2))
    }

    @Test fun `a second start keeps the first ids and remembers that it was asked for`() {
        val tracker = RefreshTracker()
        tracker.start(setOf("a"), asked = false)
        tracker.start(setOf("a", "b"), asked = true)
        val result = tracker.finish(setOf("a", "b", "c"), at = 1)!!
        assertEquals(setOf("b", "c"), result.newIds)
        assertTrue(result.asked)
        tracker.start(setOf("a"), asked = false)
        assertFalse(tracker.finish(setOf("a"), at = 2)!!.asked)
    }

    @Test fun `new articles above the first visible row`() {
        val order = listOf("n1", "n2", "a", "n3", "b")
        val new = setOf("n1", "n2", "n3")
        assertEquals(2, RefreshTracker.newAbove(order, firstVisible = 2, newIds = new))
        assertEquals(3, RefreshTracker.newAbove(order, firstVisible = 4, newIds = new))
        assertEquals(0, RefreshTracker.newAbove(order, firstVisible = 0, newIds = new))
    }

    @Test fun `a list at the top before the new articles came in counts as near the top`() {
        val order = listOf("n1", "n2", "a", "b", "c", "d")
        val new = setOf("n1", "n2")
        // It showed "a" first: the top before.
        assertTrue(RefreshTracker.wasNearTop(order, firstVisible = 2, newIds = new))
        // "b" first: one row down still counts.
        assertTrue(RefreshTracker.wasNearTop(order, firstVisible = 3, newIds = new))
        // "c" first: scrolled down.
        assertFalse(RefreshTracker.wasNearTop(order, firstVisible = 4, newIds = new))
        assertTrue(RefreshTracker.wasNearTop(order, firstVisible = 0, newIds = emptySet()))
    }
}
