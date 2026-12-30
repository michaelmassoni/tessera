package io.github.michaelmassoni.tessera.journal.engine

import java.time.LocalDate
import java.time.MonthDay

/**
 * Days with a question of their own, besides the first and last of each month (which New Year's Day,
 * Halloween and New Year's Eve are). The list in strings.xml is in this order.
 */
enum class Occasion {
    Valentines,
    LeapDay,
    Easter,
    ChristmasEve,
    Christmas,
    ;

    companion object {
        fun on(date: LocalDate): Occasion? =
            when (MonthDay.from(date)) {
                MonthDay.of(2, 14) -> Valentines
                MonthDay.of(2, 29) -> LeapDay
                MonthDay.of(12, 24) -> ChristmasEve
                MonthDay.of(12, 25) -> Christmas
                else -> Easter.takeIf { date == easter(date.year) }
            }

        /** Western Easter Sunday, by the anonymous Gregorian algorithm (Meeus, Jones and Butcher). */
        fun easter(year: Int): LocalDate {
            val a = year % 19
            val b = year / 100
            val c = year % 100
            val d = (19 * a + b - b / 4 - (b - (b + 8) / 25 + 1) / 3 + 15) % 30
            val e = (32 + 2 * (b % 4) + 2 * (c / 4) - d - c % 4) % 7
            val f = d + e - 7 * ((a + 11 * d + 22 * e) / 451) + 114
            return LocalDate.of(year, f / 31, f % 31 + 1)
        }
    }
}
