package io.github.michaelmassoni.tessera.health.engine

import kotlin.math.roundToLong

/** A heart rate reading during a workout: when, and beats a minute. */
data class HeartSample(
    val time: Long,
    val bpm: Long,
)

/** Where a workout's route stands on its page. */
enum class RouteState {
    /** No route: an indoor workout, or one entered afterwards. */
    None,

    /** Shown. */
    Shown,

    /** Another app's route: Health Connect asks before showing it. */
    NeedsConsent,
}

/**
 * A finished workout, as its page shows it (docs/health.md, Workout page): Health Connect's
 * session, its route, and what else was recorded while it ran.
 */
data class WorkoutDetail(
    val id: String,
    val type: WorkoutType,
    val start: Long,
    val end: Long,
    /** Zone offset in seconds at [end]. */
    val offset: Int,
    val pauses: List<Pause> = emptyList(),
    val title: String? = null,
    /** The package that wrote it. */
    val source: String = "",
    val ours: Boolean = true,
    /** Health's own id for it, when [ours]: editing replaces the same record. */
    val clientId: String? = null,
    val recorded: Boolean = false,
    val route: List<RoutePoint> = emptyList(),
    val routeState: RouteState = RouteState.None,
    /** Health Connect's distance over the session, when there's no route to measure. */
    val recordedMetres: Double? = null,
    val calories: Double? = null,
    val heart: List<HeartSample> = emptyList(),
    /** Whether Health may read heart rate (offered on the page when not). */
    val heartAllowed: Boolean = true,
) {
    /** Time moving: the session less its pauses. */
    val activeMillis: Long
        get() = (end - start - pauses.sumOf { (it.end ?: end).coerceAtMost(end) - it.start.coerceAtLeast(start) }).coerceAtLeast(0)

    val segments: List<List<RoutePoint>> get() = Routes.segments(route, pauses).filter { it.size > 1 }

    /** The route's length, else what Health Connect recorded over the session. */
    val metres: Double?
        get() = segments.takeIf { it.isNotEmpty() }?.let { Routes.distance(it) } ?: recordedMetres
}

/** One kilometre or mile of a route: how long it took, and how much of a whole one it was (the last is usually part). */
data class Split(
    val number: Int,
    val seconds: Long,
    val fraction: Double = 1.0,
) {
    /** Seconds a whole kilometre or mile would take at this pace. */
    val pace: Long get() = (seconds / fraction).roundToLong()
}

object WorkoutStats {
    /** A climb counts once the route rises this far above its last low (GPS altitude wanders). */
    private const val CLIMB_STEP_M = 3.0

    /** A last part shorter than this share of a kilometre or mile isn't listed: its pace means little. */
    private const val MIN_LAST_PART = 0.1

    /**
     * Each whole kilometre or mile in [segments], timed by the fixes either side of where it ends.
     * Time between segments (pauses, lost signal) doesn't count.
     */
    fun splits(
        segments: List<List<RoutePoint>>,
        unit: DistanceUnit,
    ): List<Split> {
        val length = Routes.metresPer(unit)
        val splits = mutableListOf<Split>()
        var covered = 0.0
        var moving = 0.0
        var splitStart = 0.0
        for (segment in segments) {
            for ((a, b) in segment.zipWithNext()) {
                val step = Routes.distance(a, b)
                val millis = (b.time - a.time).toDouble()
                if (step <= 0) {
                    moving += millis
                    continue
                }
                var from = 0.0
                // Where the step crosses a whole kilometre or mile, the time is shared out in proportion.
                while (covered + (step - from) >= length * (splits.size + 1)) {
                    val at = length * (splits.size + 1) - covered
                    val time = moving + millis * ((from + at) / step)
                    splits += Split(splits.size + 1, ((time - splitStart) / 1000).roundToLong())
                    splitStart = time
                    covered += at
                    from += at
                }
                covered += step - from
                moving += millis
            }
        }
        val rest = covered - length * splits.size
        if (rest / length >= MIN_LAST_PART) {
            splits += Split(splits.size + 1, ((moving - splitStart) / 1000).roundToLong(), rest / length)
        }
        return splits
    }

    /** Metres climbed over [segments], or null when the route has no altitude. */
    fun climb(segments: List<List<RoutePoint>>): Double? {
        if (segments.none { s -> s.any { it.altitude != null } }) return null
        var up = 0.0
        for (segment in segments) {
            val heights = segment.mapNotNull { it.altitude }
            if (heights.isEmpty()) continue
            // A climb starts once the route is a step above its last low, then counts every metre to
            // the top; it ends once the route is a step below that top.
            var climbing = false
            var low = heights.first()
            var top = low
            for (h in heights) {
                if (climbing) {
                    if (h > top) {
                        up += h - top
                        top = h
                    } else if (top - h >= CLIMB_STEP_M) {
                        climbing = false
                        low = h
                    }
                } else if (h < low) {
                    low = h
                } else if (h - low >= CLIMB_STEP_M) {
                    climbing = true
                    up += h - low
                    top = h
                }
            }
        }
        return up
    }

    /** Average and highest heart rate between [start] and [end], or null with no readings. */
    fun heartRate(
        samples: List<HeartSample>,
        start: Long,
        end: Long,
    ): Pair<Long, Long>? {
        val during = samples.filter { it.time in start..end }
        if (during.isEmpty()) return null
        return (during.sumOf { it.bpm }.toDouble() / during.size).roundToLong() to during.maxOf { it.bpm }
    }
}
