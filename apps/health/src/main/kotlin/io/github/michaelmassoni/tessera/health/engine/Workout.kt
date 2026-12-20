package io.github.michaelmassoni.tessera.health.engine

import kotlinx.serialization.Serializable

/** What Start offers; other apps' types show as [Other]. */
@Serializable
enum class WorkoutType { Walk, Run, Cycle, Strength, Hike, Swim, Yoga, Other }

/** A pause in a workout, in epoch milliseconds; [end] is null while paused. */
@Serializable
data class Pause(
    val start: Long,
    val end: Long? = null,
)

/**
 * The workout running now. Kept in Health's own file, so the time carries on with the app closed:
 * the elapsed time is worked out from the clock, not counted.
 */
@Serializable
data class ActiveWorkout(
    val type: WorkoutType,
    val start: Long,
    val pauses: List<Pause> = emptyList(),
) {
    val paused: Boolean get() = pauses.lastOrNull()?.let { it.end == null } == true

    /** Milliseconds of exercise so far: since [start], less the pauses. */
    fun elapsed(now: Long): Long = (now - start - pauses.sumOf { (it.end ?: now) - it.start }).coerceAtLeast(0)

    fun pause(now: Long): ActiveWorkout = if (paused) this else copy(pauses = pauses + Pause(now))

    fun resume(now: Long): ActiveWorkout = if (!paused) this else copy(pauses = pauses.dropLast(1) + pauses.last().copy(end = now))

    /**
     * The session to save, finishing at [now]: it ends when a pause still going began, and keeps
     * only finished pauses that lasted.
     */
    fun finish(now: Long): FinishedWorkout {
        val end = if (paused) pauses.last().start else now
        val done = pauses.mapNotNull { p -> p.end?.let { Pause(p.start, it) } }.filter { it.end!! > it.start && it.end <= end }
        return FinishedWorkout(type, start, end.coerceAtLeast(start), done)
    }
}

/** A workout to write to Health Connect. */
data class FinishedWorkout(
    val type: WorkoutType,
    val start: Long,
    val end: Long,
    val pauses: List<Pause>,
)
