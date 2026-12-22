package io.github.michaelmassoni.tessera.journal.engine

import java.time.LocalDate

/** Which question a page starts on. */
object Questions {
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

    /** Not 1, so "Another question" doesn't use up tomorrow's. */
    const val STEP = 7
}
