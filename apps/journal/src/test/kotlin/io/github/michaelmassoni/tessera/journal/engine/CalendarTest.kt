package io.github.michaelmassoni.tessera.journal.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime

class CalendarTest {
    @Test
    fun `weeks start on the day asked for and hold every day once`() {
        for (first in DayOfWeek.entries) {
            for (month in 1..12) {
                val weeks = MonthGrid.weeks(YearMonth.of(2026, month), first)
                assertTrue(weeks.all { it.size == 7 })
                assertEquals(List(YearMonth.of(2026, month).lengthOfMonth()) { it + 1 }, weeks.flatten().mapNotNull { it?.dayOfMonth })
                weeks.forEach { week ->
                    week.forEachIndexed { i, day ->
                        if (day !=
                            null
                        ) {
                            assertEquals(first.plus(i.toLong()), day.dayOfWeek)
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `months and their places match`() {
        val month = YearMonth.of(2026, 12)
        assertEquals(month, MonthGrid.month(MonthGrid.index(month)))
        assertEquals(month, MonthGrid.month(MonthGrid.count(month) - 1))
        assertEquals(0, MonthGrid.index(YearMonth.of(1900, 1)))
    }

    @Test
    fun `every question comes up before any comes again`() {
        val date = LocalDate.of(2026, 12, 22)
        assertEquals(30, List(30) { Questions.index(date, it, 30) }.toSet().size)
        assertEquals((Questions.index(date, 0, 30) + 1) % 30, Questions.index(date.plusDays(1), 0, 30))
        assertTrue(Questions.index(LocalDate.of(1950, 1, 1), 0, 30) in 0..29)
    }

    @Test
    fun `the reminder is later today or tomorrow`() {
        val zone = ZoneId.of("Australia/Sydney")
        val now = ZonedDateTime.of(2026, 12, 31, 20, 0, 0, 0, zone)
        assertEquals("2026-12-31T20:01", Reminder.next(now, LocalTime.of(20, 1)).toLocalDateTime().toString())
        // Exactly now is over: the alarm that just went off sets the next one.
        assertEquals("2027-01-01T20:00", Reminder.next(now, LocalTime.of(20, 0)).toLocalDateTime().toString())
        // 2:30 doesn't exist when the clocks go forward, but the reminder still comes that day.
        val spring = ZonedDateTime.of(2026, 10, 3, 12, 0, 0, 0, zone)
        assertEquals(LocalDate.of(2026, 10, 4), Reminder.next(spring, LocalTime.of(2, 30)).toLocalDate())
    }

    @Test
    fun `photos are scaled down, never up`() {
        assertEquals(2048 to 1536, Photos.storedSize(4000, 3000))
        assertEquals(800 to 600, Photos.storedSize(800, 600))
        assertEquals(1 to 2048, Photos.storedSize(1, 90_000))
    }

    @Test
    fun `photo names can't lead anywhere else`() {
        assertTrue(Photos.isName("3f2a-1.jpg"))
        listOf("../key", "a/b.jpg", "..jpg", ".jpg", "key", "a.jpg.tmp").forEach { assertFalse(it, Photos.isName(it)) }
    }
}
