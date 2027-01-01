package io.github.michaelmassoni.tessera.health.engine

import java.time.LocalDateTime
import java.time.LocalTime

/** The morning weight reminder's rules (docs/health.md, Weight reminder). */
object WeightReminders {
    /** 08:00, in minutes after midnight. */
    const val DEFAULT_TIME = 480

    /** The next time a reminder at [minutes] after midnight rings, after [now]. */
    fun next(
        minutes: Int,
        now: LocalDateTime,
    ): LocalDateTime {
        val today = now.toLocalDate().atTime(LocalTime.of(minutes / 60, minutes % 60))
        return if (today.isAfter(now)) today else today.plusDays(1)
    }

    /** The typed weight in kilograms, or null when it isn't a plausible one in [units]. */
    fun kilograms(
        typed: Double?,
        units: Units,
    ): Double? = typed?.takeIf { units.plausible(Metric.Weight, it) }?.let { units.store(Metric.Weight, it) }
}
