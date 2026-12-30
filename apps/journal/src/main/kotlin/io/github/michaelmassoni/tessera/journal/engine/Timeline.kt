package io.github.michaelmassoni.tessera.journal.engine

import java.text.Normalizer
import java.time.LocalDate
import java.time.MonthDay
import java.time.YearMonth

/** Arranges pages for the timeline: by month, from this day in earlier years, and by search. */
object Timeline {
    /** [entries] under their months, newest first. */
    fun months(entries: Collection<Entry>): List<Pair<YearMonth, List<Entry>>> =
        entries.sortedByDescending { it.date }.groupBy { YearMonth.from(it.date) }.toList()

    /**
     * The pages from [today]'s date in earlier years, the latest year first. 29 February also
     * comes back on the 28th in years without one.
     */
    fun onThisDay(
        entries: Collection<Entry>,
        today: LocalDate,
    ): List<Entry> {
        val days =
            buildSet {
                add(MonthDay.from(today))
                if (today.monthValue == 2 && today.dayOfMonth == 28 && !today.isLeapYear) add(MonthDay.of(2, 29))
            }
        return entries.filter { it.date.year < today.year && MonthDay.from(it.date) in days }.sortedByDescending { it.date }
    }

    /** The pages with every word of [query] in their text and highlight, ignoring case and accents. */
    fun search(
        entries: Collection<Entry>,
        query: String,
    ): List<Entry> {
        val words = plain(query).split(WHITESPACE).filter { it.isNotEmpty() }
        if (words.isEmpty()) return entries.toList()
        return entries.filter { entry -> plain(entry.highlight + "\n" + entry.text).let { text -> words.all { it in text } } }
    }

    private fun plain(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD).replace(MARKS, "").lowercase()

    private val MARKS = Regex("\\p{Mn}+")
    private val WHITESPACE = Regex("\\s+")
}
