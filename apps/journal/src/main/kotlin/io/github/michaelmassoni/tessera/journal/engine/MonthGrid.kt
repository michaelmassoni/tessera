package io.github.michaelmassoni.tessera.journal.engine

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/** The calendar: a month's days in weeks, and which months it can show. */
object MonthGrid {
    /** The weekdays in order, starting on [first]. */
    fun weekdays(first: DayOfWeek): List<DayOfWeek> = List(7) { first.plus(it.toLong()) }

    /** The weeks of [month], each of seven days; null where a day belongs to another month. */
    fun weeks(
        month: YearMonth,
        first: DayOfWeek,
    ): List<List<LocalDate?>> {
        val before = (month.atDay(1).dayOfWeek.value - first.value).mod(7)
        val days = List(before) { null } + List(month.lengthOfMonth()) { month.atDay(it + 1) }
        return days.chunked(7).map { week -> week + List(7 - week.size) { null } }
    }

    /** The first month the calendar goes back to. */
    val FIRST: YearMonth = YearMonth.of(1950, 1)

    /** How many months there are up to and including [current]. */
    fun count(current: YearMonth): Int = index(current) + 1

    fun index(month: YearMonth): Int =
        ChronoUnit.MONTHS
            .between(FIRST, month)
            .toInt()
            .coerceAtLeast(0)

    fun month(index: Int): YearMonth = FIRST.plusMonths(index.toLong())
}
