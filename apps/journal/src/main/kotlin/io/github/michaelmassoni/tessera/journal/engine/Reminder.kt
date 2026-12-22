package io.github.michaelmassoni.tessera.journal.engine

import java.time.LocalTime
import java.time.ZonedDateTime

/** When the daily reminder comes next. */
object Reminder {
    /** The next [time] after [now], in the zone of [now]. */
    fun next(
        now: ZonedDateTime,
        time: LocalTime,
    ): ZonedDateTime {
        val today = now.toLocalDate().atTime(time).atZone(now.zone)
        return if (today.isAfter(now)) {
            today
        } else {
            now
                .toLocalDate()
                .plusDays(1)
                .atTime(time)
                .atZone(now.zone)
        }
    }
}
