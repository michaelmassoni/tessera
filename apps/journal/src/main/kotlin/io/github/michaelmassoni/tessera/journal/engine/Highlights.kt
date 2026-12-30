package io.github.michaelmassoni.tessera.journal.engine

import java.time.LocalDate
import java.time.Month
import java.time.YearMonth

/** The days' highlights, gathered by year. */
object Highlights {
    private const val JANUARY_DAYS = 14

    /** The pages of [year] with a highlight under their months, from January: a year reads forwards. */
    fun months(
        entries: Collection<Entry>,
        year: Int,
    ): List<Pair<YearMonth, List<Entry>>> =
        entries
            .filter { it.date.year == year && it.highlight.isNotBlank() }
            .sortedBy { it.date }
            .groupBy { YearMonth.from(it.date) }
            .toList()

    /** The years to look through: from the first with a highlight to [today]'s, or [shown] if that's further. */
    fun years(
        entries: Collection<Entry>,
        today: LocalDate,
        shown: Int,
    ): IntRange {
        val first = entries.filter { it.highlight.isNotBlank() }.minOfOrNull { it.date.year } ?: today.year
        return minOf(first, today.year, shown)..maxOf(today.year, shown)
    }

    /** The year the timeline offers to look back on: this one in its last week, the last one until 14 January. */
    fun recap(today: LocalDate): Int? =
        when {
            Questions.isYearEnd(today) -> today.year
            today.month == Month.JANUARY && today.dayOfMonth <= JANUARY_DAYS -> today.year - 1
            else -> null
        }
}
