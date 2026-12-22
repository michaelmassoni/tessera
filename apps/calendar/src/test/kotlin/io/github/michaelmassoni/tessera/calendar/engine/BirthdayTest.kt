package io.github.michaelmassoni.tessera.calendar.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.MonthDay

class BirthdayTest {
    private fun of(
        date: String,
        name: String = "Grace",
        key: String = "a",
    ) = Birthday.of(key, name, date)

    @Test
    fun `reads every way contacts write a date`() {
        val known = Birthday("a", "Grace", MonthDay.of(12, 9), 1990)
        listOf("1990-12-09", "19901209", " 1990-12-09T00:00:00Z").forEach { assertEquals(it, known, of(it)) }
        listOf("--12-09", "--1209", "1604-12-09").forEach { assertEquals(it, known.copy(year = null), of(it)) }
        listOf("", "9 December", "1990-13-09", "1990-02-30", "1990").forEach { assertNull(it, of(it)) }
        assertNull(of("1990-12-09", name = " "))
    }

    @Test
    fun `starts at birth, and 29 February is the last of the month`() {
        assertEquals(LocalDate.of(1990, 12, 9), of("1990-12-09")!!.first)
        assertEquals(LocalDate.of(1970, 12, 9), of("1906-12-09")!!.first)
        assertEquals("FREQ=YEARLY", of("--12-09")!!.rrule)
        val leap = of("1992-02-29")!!
        assertEquals(LocalDate.of(1992, 2, 29), leap.first)
        assertEquals("FREQ=MONTHLY;INTERVAL=12;BYMONTHDAY=-1", leap.rrule)
        assertEquals(LocalDate.of(1970, 2, 28), of("--02-29")!!.first)
    }

    @Test
    fun `the same birthday shows once`() {
        val a = of("1990-12-09")!!
        val all = listOf(a, a.copy(year = null), a.copy(key = "b", name = "grace"), a.copy(key = "c", name = "Ada"))
        assertEquals(listOf("a", "c"), Birthday.distinct(all).map { it.key })
    }
}
