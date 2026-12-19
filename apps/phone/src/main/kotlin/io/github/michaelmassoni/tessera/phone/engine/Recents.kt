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

/**
 * A key that matches a number however it's written: its last nine digits, so "0455 123 456" and
 * "+61 455 123 456" are the same number.
 */
fun numberKey(number: String) = digits(number).takeLast(9)

/** A saved number's contact name, and its type and custom label (`Phone.TYPE`, `Phone.LABEL`). */
data class SavedNumber(
    val name: String,
    val type: Int,
    val label: String?,
)

object CallerNames {
    /**
     * Calls the call log kept without a name (saved after the call, or the log never looked it
     * up) take the contact's from [saved], keyed by [numberKey], so every call from a contact shows
     * them, as the long-press sheet already did.
     */
    fun fill(
        calls: List<CallEntry>,
        saved: Map<String, SavedNumber>,
    ): List<CallEntry> =
        calls.map { c ->
            if (c.name != null || c.number.isBlank()) {
                c
            } else {
                saved[numberKey(c.number)]?.let { c.copy(name = it.name, numberType = it.type, numberLabel = it.label) } ?: c
            }
        }
}
