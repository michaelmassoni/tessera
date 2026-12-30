package io.github.michaelmassoni.tessera.journal.engine

import java.time.LocalDate
import java.time.Month

/**
 * The questions a page can start from: [usual] ones, and [yearEnd] ones instead in the year's last week.
 * Some dates have one of their own, which comes first.
 */
data class Questions(
    val usual: List<String>,
    val yearEnd: List<String> = emptyList(),
    /** For the first day of each month, from January. */
    val monthStart: List<String> = emptyList(),
    /** For the last day of each month, from January. */
    val monthEnd: List<String> = emptyList(),
    /** In the order of [Occasion]. */
    val occasions: List<String> = emptyList(),
) {
    /** Every one of them. */
    val all: Set<String> get() = (usual + yearEnd + monthStart + monthEnd + occasions).toSet()

    /** The one for [date], after asking for another [turn] times. */
    fun at(
        date: LocalDate,
        turn: Int = 0,
    ): String {
        val own = own(date)
        if (own != null && turn == 0) return own
        val list = if (yearEnd.isNotEmpty() && isYearEnd(date)) yearEnd else usual
        return list[index(date, if (own == null) turn else turn - 1, list.size)]
    }

    /** The question only [date] has, if any. An occasion comes before the start or end of a month. */
    private fun own(date: LocalDate): String? {
        val month = date.monthValue - 1
        return Occasion.on(date)?.let { occasions.getOrNull(it.ordinal) }
            ?: monthStart.getOrNull(month).takeIf { date.dayOfMonth == 1 }
            ?: monthEnd.getOrNull(month).takeIf { date.dayOfMonth == lastDay(date) }
    }

    companion object {
        /** Not 1, so "Another question" doesn't use up tomorrow's. */
        const val STEP = 7

        private const val YEAR_END = 25

        /** The 28th in every February: a leap day has its own question. */
        private fun lastDay(date: LocalDate): Int = date.month.minLength()

        /** 25 to 31 December. */
        fun isYearEnd(date: LocalDate): Boolean = date.month == Month.DECEMBER && date.dayOfMonth >= YEAR_END

        /**
         * The place in a list of [count] questions of the one for [date], after asking for another
         * [turn] times. Every question comes up once before any comes again, as long as [count] isn't a
         * multiple of [STEP].
         */
        fun index(
            date: LocalDate,
            turn: Int,
            count: Int,
        ): Int = (date.toEpochDay() + turn.toLong() * STEP).mod(count)
    }
}
