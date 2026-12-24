package io.github.michaelmassoni.tessera.journal.engine

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * How steadily the journal is kept (docs/journal.md, Streak). A streak counts the days with a page, and
 * one missed day in any [WINDOW] doesn't end it, so a single bad evening doesn't cost weeks. Only the
 * dates matter, so filling in a missed day repairs the streak.
 */
data class Streak(
    /** Days with a page in the streak that's still going; 0 if there's none. */
    val current: Int = 0,
    val longest: Int = 0,
    val writtenToday: Boolean = false,
    /** Today has no page yet, and leaving it so would cost the streak days. */
    val atRisk: Boolean = false,
) {
    /** What today's page has just brought the streak to, if that's worth a word. */
    val milestone: Int? get() = current.takeIf { writtenToday && isMilestone(it) }

    companion object {
        /** One day in this many can be missed. */
        const val WINDOW = 7

        private val MILESTONES = setOf(3, 7, 14, 30, 50)

        fun isMilestone(days: Int): Boolean = days in MILESTONES || (days > 0 && (days % 100 == 0 || days % 365 == 0))

        /** The streak on [today] of a journal with pages on [dates]. Later dates don't count. */
        fun of(
            dates: Collection<LocalDate>,
            today: LocalDate,
        ): Streak {
            val written = dates.filterTo(HashSet()) { it <= today }
            var day = written.minOrNull() ?: return Streak()
            var current = 0
            var longest = 0
            // The latest missed day the streak spans, and the days written since.
            var missed: LocalDate? = null
            var since = 0
            while (day <= today) {
                if (day in written) {
                    current++
                    since++
                    longest = maxOf(longest, current)
                } else if (day < today) {
                    // Two misses too close: what's left is what came after the first.
                    if (!spares(missed, day)) current = since
                    missed = day
                    since = 0
                }
                day = day.plusDays(1)
            }
            val done = today in written
            return Streak(current, longest, done, atRisk = !done && since < current && !spares(missed, today))
        }

        /** Whether [day] can be missed when [missed] was the last one. */
        private fun spares(
            missed: LocalDate?,
            day: LocalDate,
        ): Boolean = missed == null || ChronoUnit.DAYS.between(missed, day) >= WINDOW

        /** The last seven days, [today] last. */
        fun week(today: LocalDate): List<LocalDate> = List(WINDOW) { today.minusDays(WINDOW - 1L - it) }
    }
}
