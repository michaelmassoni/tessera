package io.github.michaelmassoni.tessera.health.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WorkoutDetailTest {
    /** A degree of latitude is about 111.2 km: points [metres] apart heading north, one every [seconds]. */
    private fun north(
        count: Int,
        metres: Double,
        seconds: Long,
        from: Long = 0,
        altitude: (Int) -> Double? = { null },
    ) = (0 until count).map { i ->
        RoutePoint(from + i * seconds * 1000, i * metres / 111_195.0, 0.0, altitude = altitude(i))
    }

    @Test
    fun splitsTimeEachKilometre() {
        // 2.5 km at 100 m a minute: two 10-minute kilometres, then half a kilometre in 5 minutes.
        val splits = WorkoutStats.splits(listOf(north(26, 100.0, 60)), DistanceUnit.Kilometres)
        assertEquals(3, splits.size)
        assertEquals(600L, splits[0].seconds, 1)
        assertEquals(600L, splits[1].seconds, 1)
        assertEquals(0.5, splits[2].fraction, 0.01)
        assertEquals(600L, splits[2].pace, 2)
    }

    @Test
    fun splitsSkipTimeBetweenSegments() {
        // 600 m, a 20-minute pause, then 600 m more: the pause isn't in the first kilometre's time.
        val first = north(7, 100.0, 60)
        val second = north(7, 100.0, 60, from = first.last().time + 20 * 60_000).map { it.copy(latitude = it.latitude + 0.0054) }
        val splits = WorkoutStats.splits(listOf(first, second), DistanceUnit.Kilometres)
        assertEquals(600L, splits[0].seconds, 2)
        // 1.2 km: the last 200 m is listed as a part; 1.05 km's last 50 m (under a tenth) isn't.
        assertEquals(2, splits.size)
        assertEquals(1, WorkoutStats.splits(listOf(north(22, 50.0, 30)), DistanceUnit.Kilometres).size)
    }

    @Test
    fun splitsInMiles() {
        val splits = WorkoutStats.splits(listOf(north(18, 100.0, 60)), DistanceUnit.Miles)
        // 1.7 km is just over a mile: one mile in about 16 minutes, the rest too short to list.
        assertEquals(1, splits.size)
        assertEquals(966L, splits[0].seconds, 2)
    }

    private fun assertEquals(
        expected: Long,
        actual: Long,
        within: Long,
    ) = assertEquals(expected.toDouble(), actual.toDouble(), within.toDouble())

    @Test
    fun climbIgnoresWobble() {
        // Up 10 m in steps of 1, with a 2 m wobble back, then down: 10 m climbed, not the wobble.
        val heights = listOf(100.0, 101.0, 102.0, 100.0, 102.0, 104.0, 106.0, 108.0, 110.0, 105.0, 100.0)
        val climb = WorkoutStats.climb(listOf(north(heights.size, 10.0, 5) { heights[it] }))
        assertEquals(10.0, climb!!, 0.01)
        assertNull(WorkoutStats.climb(listOf(north(5, 10.0, 5))))
    }

    @Test
    fun heartRateDuringTheWorkout() {
        val samples = listOf(HeartSample(0, 200), HeartSample(10, 100), HeartSample(20, 120), HeartSample(30, 141), HeartSample(99, 190))
        assertEquals(120L to 141L, WorkoutStats.heartRate(samples, 10, 30))
        assertNull(WorkoutStats.heartRate(samples, 40, 50))
    }

    @Test
    fun activeTimeLeavesOutPauses() {
        val detail =
            WorkoutDetail("w", WorkoutType.Walk, start = 0, end = 3_600_000, offset = 0, pauses = listOf(Pause(600_000, 1_200_000)))
        assertEquals(3_000_000L, detail.activeMillis)
        // No route: Health Connect's distance.
        assertEquals(1500.0, detail.copy(recordedMetres = 1500.0).metres!!, 0.0)
    }
}
