package io.github.michaelmassoni.tessera.journal.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class PageTest {
    private val day = Page.Day(LocalDate.of(2026, 12, 22))
    private val photo = Page.Photo(day.date, "a.jpg")

    @Test
    fun `pages survive the saved state`() =
        listOf(Page.Timeline, Page.Calendar, Page.Highlights(2026), day, photo).forEach { assertEquals(it, Page.decode(it.encode())) }

    @Test
    fun `a day opens over the list it came from, and replaces another day`() {
        assertEquals(listOf(Page.Timeline, day), Page.open(listOf(Page.Timeline), day))
        assertEquals(listOf(Page.Timeline, Page.Calendar, day), Page.open(listOf(Page.Timeline, Page.Calendar), day))
        val highlights = listOf(Page.Timeline, Page.Calendar, Page.Highlights(2026))
        assertEquals(highlights, Page.open(listOf(Page.Timeline, Page.Calendar), Page.Highlights(2026)))
        assertEquals(highlights + day, Page.open(highlights, day))
        val other = Page.Day(day.date.plusDays(1))
        assertEquals(listOf(Page.Timeline, other), Page.open(listOf(Page.Timeline, day, photo), other))
    }
}
