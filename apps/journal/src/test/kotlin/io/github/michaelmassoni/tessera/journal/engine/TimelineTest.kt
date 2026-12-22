package io.github.michaelmassoni.tessera.journal.engine

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class TimelineTest {
    private fun page(
        date: String,
        text: String = "x",
    ) = Entry(LocalDate.parse(date), text)

    private fun dates(entries: List<Entry>) = entries.map { it.date.toString() }

    @Test
    fun `pages are under their months, newest first`() {
        val months = Timeline.months(listOf(page("2026-11-30"), page("2026-12-02"), page("2025-12-02"), page("2026-12-20")))
        assertEquals(listOf(YearMonth.of(2026, 12), YearMonth.of(2026, 11), YearMonth.of(2025, 12)), months.map { it.first })
        assertEquals(listOf("2026-12-20", "2026-12-02"), dates(months.first().second))
    }

    @Test
    fun `this day comes back from earlier years only`() {
        val pages = listOf(page("2026-12-22"), page("2023-12-22"), page("2025-12-22"), page("2025-12-21"), page("2027-12-22"))
        assertEquals(listOf("2025-12-22", "2023-12-22"), dates(Timeline.onThisDay(pages, LocalDate.of(2026, 12, 22))))
    }

    @Test
    fun `29 February comes back on the 28th, but not in a leap year`() {
        val pages = listOf(page("2024-02-29"), page("2023-02-28"))
        assertEquals(listOf("2024-02-29", "2023-02-28"), dates(Timeline.onThisDay(pages, LocalDate.of(2026, 2, 28))))
        assertEquals(listOf("2023-02-28"), dates(Timeline.onThisDay(pages, LocalDate.of(2028, 2, 28))))
        assertEquals(listOf("2024-02-29"), dates(Timeline.onThisDay(pages, LocalDate.of(2028, 2, 29))))
    }

    @Test
    fun `search wants every word, in any order, ignoring case and accents`() {
        val pages = listOf(page("2026-01-01", "Café with Ana"), page("2026-01-02", "Coffee with ana"), page("2026-01-03", ""))
        assertEquals(listOf("2026-01-01"), dates(Timeline.search(pages, " ANA  cafe ")))
        assertEquals(2, Timeline.search(pages, "ána").size)
        assertEquals(3, Timeline.search(pages, "  ").size)
    }
}
