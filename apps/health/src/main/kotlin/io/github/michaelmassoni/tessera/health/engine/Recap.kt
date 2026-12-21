package io.github.michaelmassoni.tessera.health.engine

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

/** A figure for the week and the same for the week before; either is null without data. */
data class Change(
    val value: Double?,
    val before: Double?,
) {
    /** This week less the week before, or null when either is missing. */
    val difference: Double? get() = if (value != null && before != null) value - before else null

    /** The difference as a share of the week before ("12% more"), or null. */
    val ratio: Double? get() = difference?.let { d -> before?.takeIf { it != 0.0 }?.let { d / it } }
}

/** A habit's week: days done, and days it asked for (a weekly habit: its target). */
data class HabitWeek(
    val id: String,
    val name: String,
    val done: Int,
    val asked: Int,
)

/** A Monday-to-Sunday week (docs/health.md, Weekly summary). */
data class Recap(
    val monday: LocalDate,
    /** Steps a day, over the days with any. */
    val steps: Change,
    /** Days the step goal was met. */
    val stepGoalDays: Int,
    /** Hours of sleep a night, over the nights with any. */
    val sleep: Change,
    /** Hours of exercise in all. */
    val exercise: Change,
    val sessions: Int,
    /** Metres in all. */
    val distance: Change,
    /** Beats a minute, averaged over the days with a reading. */
    val restingHeartRate: Change,
    /** Kilograms: the week's first and last readings. */
    val weight: Change,
    val habits: List<HabitWeek>,
) {
    val sunday: LocalDate get() = monday.plusDays(6)

    /** Nothing at all to show. */
    val isEmpty: Boolean
        get() =
            habits.isEmpty() &&
                listOf(steps, sleep, exercise, distance, restingHeartRate, weight).all { it.value == null }
}

object Recaps {
    /** When the summary is sent: Monday morning, for the week just ended. */
    val SEND_AT: LocalTime = LocalTime.of(9, 0)

    fun monday(date: LocalDate): LocalDate = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    /** The last whole week before [today]: the one the summary is about. */
    fun lastWeek(today: LocalDate): LocalDate = monday(today).minusWeeks(1)

    /** The next Monday at [SEND_AT] after [now]. */
    fun nextSend(now: LocalDateTime): LocalDateTime {
        val thisWeek = monday(now.toLocalDate()).atTime(SEND_AT)
        return if (thisWeek.isAfter(now)) thisWeek else thisWeek.plusWeeks(1)
    }

    /** The week from [monday]: each figure from [series], habits from [data]. */
    fun week(
        monday: LocalDate,
        data: HealthData,
        series: (Metric) -> Series,
    ): Recap {
        val before = monday.minusWeeks(1)

        fun days(
            metric: Metric,
            from: LocalDate,
        ) = (0L..6).mapNotNull { series(metric).days[from.plusDays(it)]?.value }

        fun average(
            metric: Metric,
            from: LocalDate,
        ) = days(metric, from).takeIf { it.isNotEmpty() }?.average()

        fun total(
            metric: Metric,
            from: LocalDate,
        ) = days(metric, from).takeIf { it.isNotEmpty() }?.sum()

        fun change(
            metric: Metric,
            of: (Metric, LocalDate) -> Double?,
        ) = Change(of(metric, monday), of(metric, before))

        val weights = (0L..6).mapNotNull { series(Metric.Weight).days[monday.plusDays(it)]?.value }
        val previousWeight =
            series(Metric.Weight)
                .days
                .filterKeys { it < monday }
                .maxByOrNull { it.key }
                ?.value
                ?.value
        val sunday = monday.plusDays(6)
        val habits =
            data.habits
                .filter { !it.archived && LocalDate.ofEpochDay(it.created) <= sunday }
                .map { habit ->
                    val progress = HabitProgress(habit, data.checkIns, habit.auto?.let { series(it.metric).days }.orEmpty())
                    val created = LocalDate.ofEpochDay(habit.created)
                    val week = (0L..6).map { monday.plusDays(it) }.filter { it >= created }
                    when (val s = habit.scheduleOn(sunday)) {
                        is Schedule.PerWeek -> {
                            HabitWeek(habit.id, habit.name, minOf(progress.doneInWeek(monday), s.times), s.times)
                        }

                        else -> {
                            HabitWeek(
                                habit.id,
                                habit.name,
                                week.count { progress.scheduled(it) && progress.done(it) },
                                week.count { progress.scheduled(it) },
                            )
                        }
                    }
                }.filter { it.asked > 0 }
        return Recap(
            monday = monday,
            steps = change(Metric.Steps, ::average),
            stepGoalDays = (0L..6).count { (series(Metric.Steps).days[monday.plusDays(it)]?.value ?: 0.0) >= data.prefs.stepGoal },
            sleep = change(Metric.Sleep, ::average),
            exercise = change(Metric.Exercise, ::total),
            sessions =
                series(Metric.Exercise).records.count {
                    LocalDate.ofEpochDay(Math.floorDiv(it.start + it.offset * 1000L, 86_400_000L)) in
                        monday..sunday
                },
            distance = change(Metric.Distance, ::total),
            restingHeartRate = change(Metric.RestingHeartRate, ::average),
            // The week's last weight against the last before it.
            weight =
                Change(
                    weights.lastOrNull(),
                    if (weights.isEmpty()) {
                        null
                    } else {
                        previousWeight
                            ?: weights.first().takeIf { weights.size > 1 }
                    },
                ),
            habits = habits,
        )
    }
}
