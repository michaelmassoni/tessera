package io.github.michaelmassoni.tessera.phone.engine

import java.time.Instant
import java.time.ZoneId

/** Home's recent calls come in two parts: missed calls not seen yet, then the rest (docs/phone.md, Tabs). */
enum class RecentSection { New, Older }

object RecentSections {
    /** A missed call is new while the call log has it unread and it came after Home was last seen ([seenUpTo], epoch ms). */
    fun isNew(
        call: CallEntry,
        seenUpTo: Long,
    ) = call.type == CallType.Missed && call.unread && call.date > seenUpTo

    /** New, then Older, each grouped by [CallLogGrouping.groups]; a part with no calls is left out. */
    fun of(
        calls: List<CallEntry>,
        seenUpTo: Long,
    ): List<Pair<RecentSection, List<CallGroup>>> {
        val (new, older) = calls.partition { isNew(it, seenUpTo) }
        return listOf(RecentSection.New to CallLogGrouping.groups(new), RecentSection.Older to CallLogGrouping.groups(older))
            .filter { it.second.isNotEmpty() }
    }
}

/** How a recent call shows when it was: the time today, the weekday this past week, else the date. */
enum class RecentTimeStyle { Time, Weekday, Date, DateWithYear }

object RecentTime {
    fun style(
        date: Long,
        now: Long,
        zone: ZoneId,
    ): RecentTimeStyle {
        val day = Instant.ofEpochMilli(date).atZone(zone).toLocalDate()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return when {
            day == today -> RecentTimeStyle.Time
            day.isBefore(today) && day.isAfter(today.minusDays(7)) -> RecentTimeStyle.Weekday
            day.year == today.year -> RecentTimeStyle.Date
            else -> RecentTimeStyle.DateWithYear
        }
    }
}
