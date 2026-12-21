package io.github.michaelmassoni.tessera.health.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class RecapTest {
    private val monday = LocalDate.parse("2026-12-14")
    private val before = monday.minusWeeks(1)

    private fun days(vararg values: Pair<LocalDate, Double>) = Series(values.associate { (d, v) -> d to Day(v) })

    @Test
    fun comparesWithTheWeekBefore() {
        val steps = days(monday to 10_000.0, monday.plusDays(1) to 6_000.0, before to 4_000.0)
        val sleep = days(monday to 7.0, monday.plusDays(2) to 8.0, before.plusDays(3) to 6.0)
        val recap =
            Recaps.week(monday, HealthData()) { m ->
                when (m) {
                    Metric.Steps -> steps
                    Metric.Sleep -> sleep
                    else -> Series.Empty
                }
            }
        // Averaged over the days with any: 8,000 a day against 4,000.
        assertEquals(8_000.0, recap.steps.value!!, 0.0)
        assertEquals(1.0, recap.steps.ratio!!, 1e-9)
        assertEquals(1, recap.stepGoalDays)
        assertEquals(1.5, recap.sleep.difference!!, 1e-9)
        assertNull(recap.exercise.value)
        assertFalse(recap.isEmpty)
    }

    @Test
    fun habitsCountTheirOwnWay() {
        val daily = Habit.create("read", "Read", Schedule.Daily, before)
        val weekly = Habit.create("gym", "Gym", Schedule.PerWeek(3), before)
        val new = Habit.create("new", "New", Schedule.Daily, monday.plusDays(4))
        val later = Habit.create("later", "Later", Schedule.Daily, monday.plusWeeks(1))
        val checkIns =
            listOf(monday, monday.plusDays(1), monday.plusDays(6)).map { CheckIn("read", it.toEpochDay()) } +
                // Twice on one day is one day; four days is still three of three.
                listOf(monday, monday, monday.plusDays(2), monday.plusDays(3), monday.plusDays(5)).map { CheckIn("gym", it.toEpochDay()) } +
                CheckIn("new", monday.plusDays(5).toEpochDay())
        val recap = Recaps.week(monday, HealthData(habits = listOf(daily, weekly, new, later), checkIns = checkIns)) { Series.Empty }
        assertEquals(
            listOf(HabitWeek("read", "Read", 3, 7), HabitWeek("gym", "Gym", 3, 3), HabitWeek("new", "New", 1, 3)),
            recap.habits,
        )
    }

    @Test
    fun weightAgainstTheLastBefore() {
        val weight = days(before.plusDays(2) to 75.0, monday.plusDays(1) to 74.6, monday.plusDays(5) to 74.2)
        val recap = Recaps.week(monday, HealthData()) { if (it == Metric.Weight) weight else Series.Empty }
        assertEquals(-0.8, recap.weight.difference!!, 1e-9)
        assertTrue(Recaps.week(monday, HealthData()) { Series.Empty }.isEmpty)
    }

    @Test
    fun sentOnMondayMorningForTheWeekBefore() {
        assertEquals(LocalDateTime.parse("2026-12-21T09:00"), Recaps.nextSend(LocalDateTime.parse("2026-12-16T12:00")))
        assertEquals(LocalDateTime.parse("2026-12-28T09:00"), Recaps.nextSend(LocalDateTime.parse("2026-12-21T09:00")))
        assertEquals(LocalDateTime.parse("2026-12-21T09:00"), Recaps.nextSend(LocalDateTime.parse("2026-12-21T08:59")))
        assertEquals(monday, Recaps.lastWeek(LocalDate.parse("2026-12-21")))
        assertEquals(monday, Recaps.lastWeek(LocalDate.parse("2026-12-27")))
    }
}
