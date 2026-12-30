package io.github.michaelmassoni.tessera.journal.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class HighlightsTest {
    private fun page(
        date: String,
        highlight: String = "x",
    ) = Entry(LocalDate.parse(date), "text", highlight = highlight)

    private val today = LocalDate.of(2026, 12, 30)

    @Test
    fun `a year's highlights run from January, without the days that have none`() {
        val pages = listOf(page("2026-12-30"), page("2026-01-02"), page("2026-12-01"), page("2026-05-01", " "), page("2025-12-31"))
        val months = Highlights.months(pages, 2026)
        assertEquals(listOf(YearMonth.of(2026, 1), YearMonth.of(2026, 12)), months.map { it.first })
        assertEquals(listOf(1, 30), months[1].second.map { it.date.dayOfMonth })
    }

    @Test
    fun `the years go from the first highlight to today`() {
        assertEquals(2024..2026, Highlights.years(listOf(page("2024-03-01"), page("2020-01-01", "")), today, 2026))
        assertEquals(2026..2026, Highlights.years(emptyList(), today, 2026))
        assertEquals(2023..2026, Highlights.years(emptyList(), today, 2023))
    }

    @Test
    fun `the recap is offered around New Year`() {
        fun on(date: String) = Highlights.recap(LocalDate.parse(date))
        assertNull(on("2026-12-24"))
        assertEquals(listOf(2026, 2026, 2026, 2026), listOf("2026-12-25", "2026-12-31", "2027-01-01", "2027-01-14").map(::on))
        assertNull(on("2027-01-15"))
    }

    @Test
    fun `a highlight alone is a page, and is searched`() {
        val page = Entry(today, highlight = "Swam in the sea")
        assertEquals(false, page.isEmpty)
        assertEquals(listOf(page), Timeline.search(listOf(page), "sea"))
    }
}
