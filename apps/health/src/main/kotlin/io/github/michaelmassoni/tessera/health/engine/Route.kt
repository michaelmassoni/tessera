package io.github.michaelmassoni.tessera.health.engine

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Walks, runs, rides and hikes are outdoors: they track a route (docs/health.md, Routes). */
val WorkoutType.tracksRoute: Boolean
    get() = this == WorkoutType.Walk || this == WorkoutType.Run || this == WorkoutType.Cycle || this == WorkoutType.Hike

/** A ride shows speed; the rest show pace. */
val WorkoutType.showsSpeed: Boolean get() = this == WorkoutType.Cycle

/** A location fix: epoch milliseconds, degrees, metres (accuracy and altitude when the fix has them). */
data class RoutePoint(
    val time: Long,
    val latitude: Double,
    val longitude: Double,
    val accuracy: Float? = null,
    val altitude: Double? = null,
    /** After a jump: starts a new line, and the gap isn't counted. */
    val newSegment: Boolean = false,
)

/** Turning fixes into a route, its distance and its pace. Plain Kotlin, so it's unit tested. */
object Routes {
    /** Fixes less accurate than this are left out of the route (they still place the dot). */
    const val MAX_ACCURACY_M = 25f

    /** A fix closer than this to the last one kept is jitter while standing still. */
    const val MIN_STEP_M = 4.0

    /** Faster than this (m/s, 180 km/h) between two fixes is a jump, not movement. */
    const val MAX_SPEED = 50.0

    private const val EARTH_RADIUS_M = 6_371_008.8

    /** The great-circle distance between two fixes, in metres. */
    fun distance(
        a: RoutePoint,
        b: RoutePoint,
    ): Double {
        val lat1 = Math.toRadians(a.latitude)
        val lat2 = Math.toRadians(b.latitude)
        val dLat = lat2 - lat1
        val dLon = Math.toRadians(b.longitude - a.longitude)
        val h = sin(dLat / 2).pow(2) + cos(lat1) * cos(lat2) * sin(dLon / 2).pow(2)
        return 2 * EARTH_RADIUS_M * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    /** Jumps in a row before the new place wins: the earlier fix was the wrong one. */
    const val JUMPS_TO_MOVE = 3

    /** What a fix does: [add] goes on the route (null: nothing), with [jumps] in a row so far. */
    data class Step(
        val add: RoutePoint?,
        val jumps: Int,
    )

    /**
     * What [next] does after [last] (the last fix kept, or null for the first) and [jumps] rejected
     * jumps in a row: kept when accurate enough, far enough to be movement and not an impossible
     * jump. A jump that repeats means [last] was the bad fix (a stale first fix, say), so the route
     * starts again from [next] in a new segment, without the jump's distance.
     */
    fun step(
        last: RoutePoint?,
        jumps: Int,
        next: RoutePoint,
    ): Step {
        if (next.accuracy != null && next.accuracy > MAX_ACCURACY_M) return Step(null, jumps)
        if (last == null) return Step(next, 0)
        if (next.time <= last.time) return Step(null, jumps)
        val d = distance(last, next)
        if (d < MIN_STEP_M) return Step(null, 0)
        if (d / ((next.time - last.time) / 1000.0) <= MAX_SPEED) return Step(next, 0)
        return if (jumps + 1 >= JUMPS_TO_MOVE) Step(next.copy(newSegment = true), 0) else Step(null, jumps + 1)
    }

    /**
     * The route as lines to draw: a pause ends one and the next fix starts another (as does a fix
     * after a jump), so the gap isn't drawn or counted.
     */
    fun segments(
        points: List<RoutePoint>,
        pauses: List<Pause>,
    ): List<List<RoutePoint>> {
        val result = mutableListOf<MutableList<RoutePoint>>()
        var previous: RoutePoint? = null
        for (p in points) {
            if (pauses.any { pause -> p.time >= pause.start && p.time < (pause.end ?: Long.MAX_VALUE) }) continue
            val prev = previous
            val broken = prev == null || p.newSegment || pauses.any { it.start > prev.time && it.start <= p.time }
            if (broken) result += mutableListOf(p) else result.last() += p
            previous = p
        }
        return result
    }

    /** Metres covered: the sum of each segment's length. */
    fun distance(segments: List<List<RoutePoint>>): Double = segments.sumOf { s -> s.zipWithNext().sumOf { (a, b) -> distance(a, b) } }

    /** Seconds per kilometre or mile, or null below 10 m (too little to be a pace). */
    fun pace(
        metres: Double,
        activeMillis: Long,
        unit: DistanceUnit,
    ): Long? {
        if (metres < MIN_PACE_M || activeMillis <= 0) return null
        return (activeMillis / 1000.0 / (metres / metresPer(unit))).toLong()
    }

    /** Kilometres or miles an hour, or null below 10 m. */
    fun speed(
        metres: Double,
        activeMillis: Long,
        unit: DistanceUnit,
    ): Double? {
        if (metres < MIN_PACE_M || activeMillis <= 0) return null
        return metres / metresPer(unit) / (activeMillis / 3_600_000.0)
    }

    /** Metres in the user's distance unit. */
    fun metresPer(unit: DistanceUnit): Double = if (unit == DistanceUnit.Miles) Units.M_PER_MILE else 1000.0

    private const val MIN_PACE_M = 10.0

    /**
     * The route file: a first line naming the workout (its start), then a fix a line, appended as
     * they come, so a long walk never rewrites the whole file.
     */
    fun header(workoutStart: Long): String = "workout,$workoutStart\n"

    fun encode(p: RoutePoint): String =
        "${p.time},${p.latitude},${p.longitude},${p.accuracy ?: ""},${p.altitude ?: ""},${if (p.newSegment) "1" else ""}\n"

    /** The fixes in [text] if it belongs to the workout that began at [workoutStart]; a torn last line is skipped. */
    fun decode(
        text: String,
        workoutStart: Long,
    ): List<RoutePoint> {
        val lines = text.lineSequence().filter { it.isNotBlank() }.toList()
        if (lines.firstOrNull() != header(workoutStart).trim()) return emptyList()
        return lines.drop(1).mapNotNull { line ->
            val f = line.split(',')
            if (f.size != 6) return@mapNotNull null
            RoutePoint(
                time = f[0].toLongOrNull() ?: return@mapNotNull null,
                latitude = f[1].toDoubleOrNull() ?: return@mapNotNull null,
                longitude = f[2].toDoubleOrNull() ?: return@mapNotNull null,
                accuracy = f[3].toFloatOrNull(),
                altitude = f[4].toDoubleOrNull(),
                newSegment = f[5] == "1",
            )
        }
    }
}
