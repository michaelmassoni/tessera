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
    fun `the year's last week has its own questions`() {
        val questions = Questions(List(34) { "usual" }, List(8) { "year $it" })
        assertEquals("usual", questions.at(LocalDate.of(2026, 12, 24)))
        assertEquals("usual", questions.at(LocalDate.of(2027, 1, 1)))
        assertEquals("usual", questions.at(LocalDate.of(2026, 11, 30)))
        val week = List(7) { LocalDate.of(2026, 12, 25).plusDays(it.toLong()) }
        assertEquals(
            7,
            week
                .map { questions.at(it) }
                .filter { it.startsWith("year") }
                .toSet()
                .size,
        )
        assertEquals(8, List(8) { questions.at(week[0], it) }.toSet().size)
    }

    @Test
    fun `some dates have a question of their own, before the others`() {
        val questions =
            Questions(
                List(34) {
                    "usual"
                },
                List(8) { "year" },
                List(12) { "start ${it + 1}" },
                List(12) { "end ${it + 1}" },
                Occasion.entries.map { it.name },
            )

        fun on(date: String) = questions.at(LocalDate.parse(date))
        assertEquals(
            listOf("start 1", "start 7", "end 4", "end 10", "end 12"),
            listOf("2027-01-01", "2027-07-01", "2027-04-30", "2027-10-31", "2027-12-31").map(::on),
        )
        assertEquals(listOf("Valentines", "ChristmasEve", "Christmas"), listOf("2027-02-14", "2027-12-24", "2027-12-25").map(::on))
        // February's comes a day early in a leap year, so both are seen.
        assertEquals(listOf("end 2", "end 2", "LeapDay"), listOf("2027-02-28", "2028-02-28", "2028-02-29").map(::on))
        // Easter on the last or first day of a month.
        assertEquals(listOf("Easter", "Easter", "start 4"), listOf("2024-03-31", "2029-04-01", "2027-04-01").map(::on))
        assertEquals("usual", on("2027-07-02"))
        assertEquals("usual", questions.at(LocalDate.of(2027, 7, 1), 1))
        assertEquals("year", questions.at(LocalDate.of(2027, 12, 25), 1))
    }

    @Test
    fun `Easter is worked out for any year`() {
        val known = listOf("1961-04-02", "2000-04-23", "2008-03-23", "2025-04-20", "2026-04-05", "2027-03-28", "2038-04-25")
        known.map(LocalDate::parse).forEach { assertEquals(it, Occasion.easter(it.year)) }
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
