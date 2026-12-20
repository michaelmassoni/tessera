package io.github.michaelmassoni.tessera.health.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkoutTest {
    private val min = 60_000L

    @Test
    fun elapsedLeavesOutPauses() {
        var w = ActiveWorkout(WorkoutType.Run, start = 0)
        assertEquals(10 * min, w.elapsed(10 * min))
        w = w.pause(10 * min)
        assertTrue(w.paused)
        assertEquals(10 * min, w.elapsed(15 * min))
        // Pausing twice changes nothing.
        assertEquals(w, w.pause(12 * min))
        w = w.resume(15 * min)
        assertFalse(w.paused)
        assertEquals(15 * min, w.elapsed(20 * min))
        assertEquals(w, w.resume(21 * min))
    }

    @Test
    fun finishingWhilePausedEndsWhenThePauseBegan() {
        val w = ActiveWorkout(WorkoutType.Walk, 0).pause(5 * min).resume(6 * min).pause(30 * min)
        val done = w.finish(40 * min)
        assertEquals(30 * min, done.end)
        assertEquals(listOf(Pause(5 * min, 6 * min)), done.pauses)
    }

    @Test
    fun finishingRunningEndsNow() {
        val done = ActiveWorkout(WorkoutType.Cycle, 0).finish(45 * min)
        assertEquals(45 * min, done.end)
        assertEquals(WorkoutType.Cycle, done.type)
        assertTrue(done.pauses.isEmpty())
    }
}
