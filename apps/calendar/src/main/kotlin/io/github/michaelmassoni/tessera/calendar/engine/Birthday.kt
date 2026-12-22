package io.github.michaelmassoni.tessera.calendar.engine

import java.time.DateTimeException
import java.time.LocalDate
import java.time.MonthDay

/** A contact's birthday. [key] is the contact, [year] null when only the day is known. */
data class Birthday(
    val key: String,
    val name: String,
    val day: MonthDay,
    val year: Int?,
) {
    /**
     * 29 February is the last day of February in other years. Said as every 12 months: Android skips the other
     * years of a yearly rule that starts on that day.
     */
    val rrule: String
        get() = if (day == LEAP_DAY) "FREQ=MONTHLY;INTERVAL=12;BYMONTHDAY=-1" else "FREQ=YEARLY"

    /** The first one shown: the day they were born, though not before the calendar database's own start. */
    val first: LocalDate
        get() = day.atYear(maxOf(year ?: FIRST_YEAR, FIRST_YEAR))

    companion object {
        private val LEAP_DAY = MonthDay.of(2, 29)
        private const val FIRST_YEAR = 1970

        // Apple's address book writes 1604 when the year isn't known.
        private const val NO_YEAR = 1604
        private val full = Regex("""^(\d{4})-?(\d{2})-?(\d{2})(?:[T ].*)?$""")
        private val yearless = Regex("""^--(\d{2})-?(\d{2})(?:[T ].*)?$""")

        /** Reads the dates contacts hold: 1990-12-05, 19901205, --12-05, --1205, with or without a time. */
        fun of(
            key: String,
            name: String,
            date: String,
        ): Birthday? {
            if (name.isBlank()) return null
            val text = date.trim()
            val parts =
                full.matchEntire(text)?.destructured?.toList()
                    ?: yearless.matchEntire(text)?.let { listOf("$NO_YEAR") + it.destructured.toList() }
            val (year, month, day) = parts?.map(String::toInt) ?: return null
            return try {
                Birthday(key, name.trim(), MonthDay.of(month, day), year.takeIf { it > NO_YEAR })
            } catch (_: DateTimeException) {
                null
            }
        }

        /** One each: the same person can be two contacts, and one contact can hold the date twice. */
        fun distinct(all: List<Birthday>): List<Birthday> = all.distinctBy { it.key }.distinctBy { it.name.lowercase() to it.day }
    }
}
