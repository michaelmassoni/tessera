package io.github.michaelmassoni.tessera.health.engine

import kotlinx.serialization.Serializable

/** The step counter's last reading: its value, when it was read and when the phone last started (epoch ms). */
@Serializable
data class StepState(
    val counter: Long,
    val at: Long,
    val bootAt: Long,
)

/** Steps walked from [start] to [end], to be written as one record. */
data class StepInterval(
    val start: Long,
    val end: Long,
    val steps: Long,
)

/**
 * The phone's step counter (`TYPE_STEP_COUNTER`) counts steps since the phone started. Each read
 * gives the steps since the one before; a restart sets the counter back to zero.
 */
object StepCounter {
    /** Boot times read a little apart (the clock moves between reads) are the same boot. */
    private const val BOOT_SLACK_MS = 60_000L

    /**
     * The next state, and the steps since [previous] (null for the first read, which only sets a
     * starting point, or when nothing was walked).
     */
    fun next(
        previous: StepState?,
        counter: Long,
        now: Long,
        bootAt: Long,
    ): Pair<StepState, StepInterval?> {
        val state = StepState(counter, now, bootAt)
        if (previous == null || now <= previous.at) return state to null
        val rebooted = kotlin.math.abs(bootAt - previous.bootAt) > BOOT_SLACK_MS || counter < previous.counter
        val steps = if (rebooted) counter else counter - previous.counter
        // After a restart the steps were walked since it, not since the last read.
        val start = if (rebooted) maxOf(previous.at, bootAt) else previous.at
        if (steps <= 0 || start >= now) return state to null
        return state to StepInterval(start, now, steps)
    }
}
