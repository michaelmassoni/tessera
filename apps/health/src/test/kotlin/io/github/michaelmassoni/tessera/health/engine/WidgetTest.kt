package io.github.michaelmassoni.tessera.health.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class WidgetTest {
    // A Wednesday.
    private val today = LocalDate.of(2026, 12, 16)
    private val start = today.minusDays(10)

    private fun habit(
        id: String,
        schedule: Schedule = Schedule.Daily,
        target: Int = 1,
    ) = Habit.create(id, id.replaceFirstChar { it.uppercase() }, schedule, start, target)

    @Test fun `today's habits as Today lists them, less archived and automatic ones`() {
        val data =
            HealthData(
                habits =
                    listOf(
                        habit("read"),
                        // Mondays only: not today, and not done today.
                        habit("gym", Schedule.Weekdays(setOf(1))),
                        // Weekly habits show every day.
                        habit("swim", Schedule.PerWeek(2)),
                        habit("old").copy(archived = true),
                        habit("walk").copy(auto = AutoGoal(Metric.Steps, 10_000.0)),
                    ),
            )
        assertEquals(listOf("read", "swim"), Widget.model(data, today, null, null).habits.map { it.id })
    }

    @Test fun `a habit done today stays listed even off its schedule`() {
        val data =
            HealthData(habits = listOf(habit("gym", Schedule.Weekdays(setOf(1))))).checkIn("gym", today, 1)
        val row = row(data)
        assertEquals(true, row.done)
        assertEquals(-1, row.tickDelta)
    }

    /** The single habit row the widget shows for [data] on [day]. */
    private fun row(
        data: HealthData,
        day: LocalDate = today,
    ) = Widget.model(data, day, null, null).habits.single()

    @Test fun `ticking follows Today's chip`() {
        val once = HealthData(habits = listOf(habit("read")))
        assertEquals(1, row(once).tickDelta)
        assertEquals(-1, row(once.checkIn("read", today, 1)).tickDelta)

        // A target of 3: each tick adds one, also past the target.
        var water = HealthData(habits = listOf(habit("water", target = 3)))
        repeat(3) { water = water.checkIn("water", today, row(water).tickDelta) }
        assertEquals(3, row(water).count)
        assertEquals(true, row(water).done)
        assertEquals(1, row(water).tickDelta)
        // Yesterday's check-ins don't count today.
        assertEquals(0, row(water, today.plusDays(1)).count)
    }

    @Test fun `steps live, from the app's last read, stale or not readable`() {
        val data = HealthData(prefs = Prefs(stepGoal = 8_000))
        val seenToday = StepsSeen(today.toEpochDay(), 6_240)
        val seenYesterday = StepsSeen(today.toEpochDay() - 1, 9_999)

        assertEquals(WidgetSteps(7_000, 8_000), Widget.model(data, today, 7_000, seenToday).steps)
        assertEquals(WidgetSteps(6_240, 8_000), Widget.model(data, today, null, seenToday).steps)
        assertEquals(WidgetSteps(null, 8_000), Widget.model(data, today, null, seenYesterday).steps)
        assertNull(Widget.model(data, today, null, null).steps)

        assertEquals(0.78f, WidgetSteps(6_240, 8_000).fraction, 0.001f)
        assertEquals(1f, WidgetSteps(12_000, 8_000).fraction)
        assertEquals(0f, WidgetSteps(null, 8_000).fraction)
        assertEquals(0f, WidgetSteps(500, 0).fraction)
    }
}
