package io.github.michaelmassoni.tessera.messages.engine

import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** How long ago a message was, which decides how its time is written. */
sealed interface Ago {
    /** Under a minute. */
    data object Now : Ago

    /** Under an hour: "36 min". */
    data class Minutes(
        val minutes: Int,
    ) : Ago

    /** Earlier today: the time. */
    data object Today : Ago

    data object Yesterday : Ago

    /** In the last week: the day's name. */
    data object ThisWeek : Ago

    /** This year: the month and day. */
    data object ThisYear : Ago

    data object Older : Ago
}

object Stamps {
    /** How long before [now] the time [at] was, in the user's [zone]. A time ahead of [now] counts as now. */
    fun ago(
        at: Long,
        now: Long,
        zone: ZoneId,
    ): Ago {
        val elapsed = now - at
        val day = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val days = ChronoUnit.DAYS.between(day, today)
        return when {
            elapsed < 60_000 -> Ago.Now
            elapsed < 3_600_000 -> Ago.Minutes((elapsed / 60_000).toInt())
            days <= 0L -> Ago.Today
            days == 1L -> Ago.Yesterday
            days < 7 -> Ago.ThisWeek
            day.year == today.year -> Ago.ThisYear
            else -> Ago.Older
        }
    }
}
