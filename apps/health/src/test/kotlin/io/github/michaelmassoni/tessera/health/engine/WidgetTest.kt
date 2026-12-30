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

    @Test fun `what is ticked off is hidden only where the settings say so`() {
        val data =
            HealthData(
                habits = listOf(habit("read"), habit("water", target = 3)),
            ).checkIn("read", today, 1).checkIn("water", today, 1)
        val key = DoseKey("creatine", today.toEpochDay(), "t")
        val doses = listOf(WidgetDose(key, "Creatine", null, true), WidgetDose(key.copy(timeId = "u"), "Iron", null, false))
        val model = Widget.model(data, today, null, null).copy(doses = doses)
        assertEquals(model, model.shown(true, WidgetList.All, hideDoneHabits = false, hideTakenDoses = false))
        val habitsHidden = model.shown(true, WidgetList.All, hideDoneHabits = true, hideTakenDoses = false)
        // A habit done once of three times stays.
        assertEquals(listOf("water"), habitsHidden.habits.map { it.id })
        assertEquals(doses, habitsHidden.doses)
        val dosesHidden = model.shown(true, WidgetList.All, hideDoneHabits = false, hideTakenDoses = true)
        assertEquals(listOf("Iron"), dosesHidden.doses.map { it.name })
        assertEquals(2, dosesHidden.habits.size)
        assertEquals(false, dosesHidden.allDone)
    }

    @Test fun `a widget can list only habits or only doses, with or without steps`() {
        val data = HealthData(habits = listOf(habit("read"))).checkIn("read", today, 1)
        val dose = WidgetDose(DoseKey("creatine", today.toEpochDay(), "t"), "Creatine", null, false)
        val model = Widget.model(data, today, 6_240, null).copy(doses = listOf(dose))
        val habits = model.shown(showSteps = false, WidgetList.Habits, hideDoneHabits = true, hideTakenDoses = false)
        assertNull(habits.steps)
        // The dose still due isn't this widget's to list.
        assertEquals(true, habits.habits.isEmpty() && habits.doses.isEmpty() && habits.allDone)
        val doses = model.shown(showSteps = true, WidgetList.Doses, hideDoneHabits = false, hideTakenDoses = false)
        assertEquals(6_240L, doses.steps?.steps)
        assertEquals(listOf(dose), doses.doses)
        assertEquals(true, doses.habits.isEmpty())
    }

    @Test fun `everything ticked off and hidden is not the same as nothing due`() {
        val data = HealthData(habits = listOf(habit("read"))).checkIn("read", today, 1)
        assertEquals(
            true,
            Widget.model(data, today, null, null).shown(true, WidgetList.All, hideDoneHabits = true, hideTakenDoses = true).allDone,
        )
        assertEquals(
            false,
            Widget.model(HealthData(), today, null, null).shown(true, WidgetList.All, hideDoneHabits = true, hideTakenDoses = true).allDone,
        )
    }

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
