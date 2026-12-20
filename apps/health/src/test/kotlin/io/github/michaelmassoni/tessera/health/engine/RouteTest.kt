package io.github.michaelmassoni.tessera.health.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteTest {
    /** A fix [metres] north of 51.5° N, 0° E, at [seconds]. */
    private fun north(
        metres: Double,
        seconds: Long,
        accuracy: Float? = 5f,
    ) = RoutePoint(seconds * 1000, 51.5 + metres / 111_195.0, 0.0, accuracy)

    @Test
    fun distanceIsGreatCircle() {
        // One degree of latitude is about 111.2 km.
        val d = Routes.distance(RoutePoint(0, 0.0, 0.0), RoutePoint(0, 1.0, 0.0))
        assertEquals(111_195.0, d, 5.0)
        // London to Paris, about 343.5 km.
        val lp = Routes.distance(RoutePoint(0, 51.5074, -0.1278), RoutePoint(0, 48.8566, 2.3522))
        assertEquals(343_500.0, lp, 1_000.0)
    }

    @Test
    fun keepsMovementAndDropsJitterJumpsAndPoorFixes() {
        val first = north(0.0, 0)
        assertEquals(first, Routes.step(null, 0, first).add)
        assertNull(Routes.step(null, 0, north(0.0, 0, accuracy = 40f)).add)
        // Standing still: 2 m of drift.
        assertNull(Routes.step(first, 0, north(2.0, 3)).add)
        // Walking: 6 m in 4 s.
        assertEquals(north(6.0, 4), Routes.step(first, 0, north(6.0, 4)).add)
        // 500 m in 2 s is a jump.
        assertEquals(Routes.Step(null, 1), Routes.step(first, 0, north(500.0, 2)))
        // Out of order.
        assertNull(Routes.step(north(0.0, 10), 0, north(10.0, 5)).add)
        // No accuracy reported: kept.
        assertEquals(north(10.0, 5, accuracy = null), Routes.step(first, 0, north(10.0, 5, accuracy = null)).add)
    }

    @Test
    fun aJumpThatRepeatsStartsANewSegmentWithoutItsDistance() {
        // The phone's first fix was stale, 9,000 km away; then it finds where it really is.
        val stale = RoutePoint(0, 39.2, -123.1, 5f)
        var points = listOf(stale)
        var jumps = 0
        for (s in 1L..6L) {
            val step = Routes.step(points.last(), jumps, north(s * 5.0, s))
            jumps = step.jumps
            step.add?.let { points = points + it }
        }
        // The first two jumps are refused, the third moves the route, and then it walks on.
        assertEquals(5, points.size)
        assertTrue(points[1].newSegment)
        val segments = Routes.segments(points, emptyList())
        assertEquals(listOf(1, 4), segments.map { it.size })
        assertEquals(15.0, Routes.distance(segments), 0.5)
    }

    @Test
    fun aPauseSplitsTheRouteAndItsGapIsNotCounted() {
        val points = listOf(north(0.0, 0), north(100.0, 60), north(200.0, 120), north(900.0, 300), north(1000.0, 360))
        val pauses = listOf(Pause(start = 150_000, end = 290_000))
        val segments = Routes.segments(points, pauses)
        assertEquals(2, segments.size)
        assertEquals(3, segments[0].size)
        assertEquals(2, segments[1].size)
        assertEquals(300.0, Routes.distance(segments), 1.0)
    }

    @Test
    fun fixesDuringAPauseAreLeftOut() {
        val points = listOf(north(0.0, 0), north(100.0, 60), north(150.0, 200), north(300.0, 400))
        // Still paused at 200 s; the one at 400 s is after resuming.
        val segments = Routes.segments(points, listOf(Pause(start = 100_000, end = 350_000)))
        assertEquals(listOf(2, 1), segments.map { it.size })
        assertEquals(100.0, Routes.distance(segments), 1.0)
        // A pause still going leaves out everything after it.
        assertEquals(listOf(2), Routes.segments(points, listOf(Pause(start = 100_000))).map { it.size })
    }

    @Test
    fun paceAndSpeedInTheUsersUnits() {
        // 5 km in 25 minutes: 5:00 a kilometre, 12 km/h.
        assertEquals(300L, Routes.pace(5000.0, 25 * 60_000L, DistanceUnit.Kilometres))
        assertEquals(12.0, Routes.speed(5000.0, 25 * 60_000L, DistanceUnit.Kilometres)!!, 1e-9)
        // A mile in 8 minutes.
        assertEquals(480L, Routes.pace(Units.M_PER_MILE, 8 * 60_000L, DistanceUnit.Miles))
        assertEquals(7.5, Routes.speed(Units.M_PER_MILE, 8 * 60_000L, DistanceUnit.Miles)!!, 1e-9)
        // Too little to tell.
        assertNull(Routes.pace(5.0, 60_000L, DistanceUnit.Kilometres))
        assertNull(Routes.speed(500.0, 0L, DistanceUnit.Kilometres))
    }

    @Test
    fun theFileRoundTripsAndBelongsToOneWorkout() {
        val points =
            listOf(RoutePoint(1_000, 51.5, -0.12, 4.5f, 30.25), RoutePoint(3_000, 51.50004, -0.12001, null, null, newSegment = true))
        val text = Routes.header(42) + points.joinToString("") { Routes.encode(it) }
        assertEquals(points, Routes.decode(text, 42))
        // Another workout's file.
        assertEquals(emptyList<RoutePoint>(), Routes.decode(text, 43))
        // A line cut short by a crash is skipped.
        assertEquals(points, Routes.decode(text + "5000,51.5", 42))
    }

    @Test
    fun outdoorTypesTrackARoute() {
        assertEquals(
            setOf(WorkoutType.Walk, WorkoutType.Run, WorkoutType.Cycle, WorkoutType.Hike),
            WorkoutType.entries.filter { it.tracksRoute }.toSet(),
        )
        assertTrue(WorkoutType.Cycle.showsSpeed)
        assertFalse(WorkoutType.Run.showsSpeed)
    }
}
