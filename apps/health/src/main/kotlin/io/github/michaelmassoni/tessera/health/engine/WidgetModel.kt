package io.github.michaelmassoni.tessera.health.engine

import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Today's step total as Health last read it (docs/health.md, Widget): kept for the widget. */
@Serializable
data class StepsSeen(
    /** Epoch day. */
    val day: Long,
    val steps: Long,
)

/** One habit row on the widget. */
data class WidgetHabit(
    val id: String,
    val name: String,
    val count: Int,
    val target: Int,
    val done: Boolean,
    /** A weekly habit's days done this week and its target. */
    val week: Pair<Int, Int>? = null,
) {
    /** What ticking does: the same as Today's chip (adds one, or takes back a done once-a-day habit). */
    val tickDelta: Int get() = if (done && target == 1 && count > 0) -1 else 1
}

/** One of today's doses on the widget, under its time. */
data class WidgetDose(
    val key: DoseKey,
    val name: String,
    val time: LocalTime?,
    val taken: Boolean,
)

/** The widget's steps row. [steps] is null when the last total read isn't today's ("Open Health to update"). */
data class WidgetSteps(
    val steps: Long?,
    val goal: Int,
) {
    /** How full the bar is, 0…1. */
    val fraction: Float get() = if (steps == null || goal <= 0) 0f else (steps.toFloat() / goal).coerceIn(0f, 1f)
}

/** What a widget lists to tick off. */
enum class WidgetList { All, Habits, Doses }

/** What the widget shows. [steps] is null when Health can't read steps at all (the row is left out). */
data class WidgetModel(
    val steps: WidgetSteps?,
    val habits: List<WidgetHabit>,
    val doses: List<WidgetDose> = emptyList(),
    /** Nothing is left to list because it's all ticked off, not because nothing was due. */
    val allDone: Boolean = false,
) {
    /** Only what one widget's settings show: a done habit or a taken dose can be left out once ticked off. */
    fun shown(
        showSteps: Boolean,
        list: WidgetList,
        hideDoneHabits: Boolean,
        hideTakenDoses: Boolean,
    ): WidgetModel {
        val listedHabits = if (list == WidgetList.Doses) emptyList() else habits
        val listedDoses = if (list == WidgetList.Habits) emptyList() else doses
        val leftHabits = listedHabits.filterNot { hideDoneHabits && it.done }
        val leftDoses = listedDoses.filterNot { hideTakenDoses && it.taken }
        val any = listedHabits.isNotEmpty() || listedDoses.isNotEmpty()
        return copy(
            steps = steps.takeIf { showSteps },
            habits = leftHabits,
            doses = leftDoses,
            allDone = any && leftHabits.isEmpty() && leftDoses.isEmpty(),
        )
    }
}

object Widget {
    /** The doses to tick off at [now], as Today lists them, less the skipped ones. */
    fun doses(
        data: MedicationData,
        now: LocalDateTime,
    ): List<WidgetDose> =
        data
            .checklist(now)
            .filterNot { it.skipped }
            .map { WidgetDose(it.key, it.medication.name, it.time.time.takeUnless { _ -> it.time.anyTime }, it.taken) }

    /**
     * The widget for [today]. [live] is today's total read just now (when Health may read in the
     * background); otherwise [seen] is the last total the app read.
     */
    fun model(
        data: HealthData,
        today: LocalDate,
        live: Long?,
        seen: StepsSeen?,
    ): WidgetModel {
        val goal = data.prefs.stepGoal
        val steps =
            when {
                live != null -> WidgetSteps(live, goal)
                seen == null -> null
                seen.day == today.toEpochDay() -> WidgetSteps(seen.steps, goal)
                else -> WidgetSteps(null, goal)
            }
        // Today's chips, less the habits a record ticks (the widget has no records to judge them by).
        val habits =
            data.habits
                .filter { !it.archived && it.auto == null }
                .mapNotNull { habit ->
                    val progress = HabitProgress(habit, data.checkIns)
                    val done = progress.done(today)
                    if (!progress.onToday(today)) return@mapNotNull null
                    WidgetHabit(habit.id, habit.name, progress.count(today), habit.target, done, progress.week(today))
                }
        return WidgetModel(steps, habits)
    }
}
