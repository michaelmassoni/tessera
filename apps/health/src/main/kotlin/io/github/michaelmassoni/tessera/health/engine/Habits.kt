package io.github.michaelmassoni.tessera.health.engine

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** When a habit is due. */
@Serializable
sealed interface Schedule {
    @Serializable
    @SerialName("daily")
    data object Daily : Schedule

    /** On these days of the week (1 = Monday … 7 = Sunday). */
    @Serializable
    @SerialName("weekdays")
    data class Weekdays(
        val days: Set<Int>,
    ) : Schedule

    /** Any [times] days of each week (Monday to Sunday). */
    @Serializable
    @SerialName("per_week")
    data class PerWeek(
        val times: Int,
    ) : Schedule
}

/** A schedule in force from [from] (an epoch day) on. */
@Serializable
data class ScheduleFrom(
    val from: Long,
    val schedule: Schedule,
)

/** A habit that a Health Connect record completes on its own: steps or hours of sleep at least [atLeast]. */
@Serializable
data class AutoGoal(
    val metric: Metric,
    val atLeast: Double,
)

@Serializable
data class Habit(
    val id: String,
    val name: String,
    /** The schedules in force, oldest first; the last is the current one. Never empty. */
    val schedules: List<ScheduleFrom>,
    /** Check-ins a day that count as done. */
    val target: Int = 1,
    /** Reminder time, minutes after midnight. */
    val reminder: Int? = null,
    val auto: AutoGoal? = null,
    val archived: Boolean = false,
    /** Epoch day the habit was added: days before it are neither done nor missed. */
    val created: Long,
) {
    val schedule: Schedule get() = schedules.last().schedule

    fun scheduleOn(date: LocalDate): Schedule {
        val day = date.toEpochDay()
        return schedules.lastOrNull { it.from <= day }?.schedule ?: schedules.first().schedule
    }

    /** Changes the schedule from [today] on; earlier days keep the one they had. */
    fun withSchedule(
        schedule: Schedule,
        today: LocalDate,
    ): Habit {
        if (schedule == this.schedule) return this
        val day = today.toEpochDay()
        // Changed again the same day (or on the day it was made): replace, don't stack.
        val kept = schedules.filter { it.from < day }
        return copy(schedules = kept + ScheduleFrom(maxOf(day, created), schedule))
    }

    companion object {
        fun create(
            id: String,
            name: String,
            schedule: Schedule,
            today: LocalDate,
            target: Int = 1,
        ) = Habit(id, name, listOf(ScheduleFrom(today.toEpochDay(), schedule)), target, created = today.toEpochDay())
    }
}

@Serializable
data class CheckIn(
    val habitId: String,
    /** Epoch day. */
    val day: Long,
    val count: Int = 1,
    val note: String = "",
)

/** One day in a habit's grid. */
enum class Cell { Done, Missed, Off, Future, Before }

/** Streaks, completion and the grid, from a habit's check-ins and (for automatic goals) its metric's days. */
class HabitProgress(
    private val habit: Habit,
    checkIns: List<CheckIn>,
    private val metricDays: Map<LocalDate, Day> = emptyMap(),
) {
    private val counts: Map<Long, Int> =
        checkIns.filter { it.habitId == habit.id }.groupBy { it.day }.mapValues { (_, list) -> list.sumOf { it.count } }

    fun count(date: LocalDate): Int = counts[date.toEpochDay()] ?: 0

    /** Done on [date]: enough check-ins, or the automatic goal met. */
    fun done(date: LocalDate): Boolean {
        if (count(date) >= habit.target) return true
        val auto = habit.auto ?: return false
        val value = metricDays[date]?.value ?: return false
        return value >= auto.atLeast
    }

    /** Whether [date] is one of the habit's days. Every day counts for a weekly target. */
    fun scheduled(date: LocalDate): Boolean =
        when (val s = habit.scheduleOn(date)) {
            Schedule.Daily -> true
            is Schedule.Weekdays -> date.dayOfWeek.value in s.days
            is Schedule.PerWeek -> true
        }

    /** Due today: scheduled and not done (a weekly habit: the week's target not met yet). */
    fun due(today: LocalDate): Boolean =
        when (val s = habit.scheduleOn(today)) {
            is Schedule.PerWeek -> !done(today) && doneInWeek(today) < s.times
            else -> scheduled(today) && !done(today)
        }

    private fun weekStart(date: LocalDate) = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    /** Days done in [date]'s week (Monday to Sunday). */
    fun doneInWeek(date: LocalDate): Int {
        val start = weekStart(date)
        return (0L..6).count { done(start.plusDays(it)) }
    }

    /** Whether [date]'s week met a weekly target. */
    fun weekMet(date: LocalDate): Boolean {
        val s = habit.scheduleOn(date) as? Schedule.PerWeek ?: return false
        return doneInWeek(date) >= s.times
    }

    private val created: LocalDate = LocalDate.ofEpochDay(habit.created)

    /**
     * The current streak: scheduled days in a row that were done, counting back from [today]
     * (today not done yet doesn't break it). For a weekly target, weeks in a row that met it.
     */
    fun streak(today: LocalDate): Int =
        if (habit.scheduleOn(today) is Schedule.PerWeek) {
            var week = weekStart(today)
            var n = 0
            if (!weekMet(week)) week = week.minusWeeks(1)
            while (!week.plusDays(6).isBefore(created) && habit.scheduleOn(week) is Schedule.PerWeek && weekMet(week)) {
                n++
                week = week.minusWeeks(1)
            }
            n
        } else {
            var date = today
            var n = 0
            while (!date.isBefore(created)) {
                if (scheduled(date)) {
                    if (done(date)) {
                        n++
                    } else if (date != today) {
                        break
                    }
                }
                date = date.minusDays(1)
            }
            n
        }

    /** The longest run of scheduled days done (or weeks met), up to [today]. */
    fun best(today: LocalDate): Int {
        var best = 0
        var run = 0
        if (habit.schedule is Schedule.PerWeek) {
            var week = weekStart(created)
            while (!week.isAfter(today)) {
                if (weekMet(week)) {
                    run++
                    best = maxOf(best, run)
                } else if (week != weekStart(today)) {
                    run = 0
                }
                week = week.plusWeeks(1)
            }
            return best
        }
        var date = created
        while (!date.isAfter(today)) {
            if (scheduled(date)) {
                if (done(date)) {
                    run++
                    best = maxOf(best, run)
                } else if (date != today) {
                    run = 0
                }
            }
            date = date.plusDays(1)
        }
        return best
    }

    /** Share of scheduled days done in the 30 days to [today] (since the habit was added); null before any. */
    fun completion(today: LocalDate): Double? {
        val from = maxOf(today.minusDays(29), created)
        var scheduled = 0
        var done = 0
        var date = from
        while (!date.isAfter(today)) {
            val isToday = date == today
            if (scheduled(date) && !(isToday && !done(date))) {
                scheduled++
                if (done(date)) done++
            }
            date = date.plusDays(1)
        }
        if (habit.schedule is Schedule.PerWeek) {
            // Done days against the days the target asked for.
            val weeks = ((today.toEpochDay() - from.toEpochDay()) / 7.0).coerceAtLeast(1.0)
            val asked = weeks * (habit.schedule as Schedule.PerWeek).times
            val doneDays = (0..(today.toEpochDay() - from.toEpochDay())).count { done(from.plusDays(it)) }
            return (doneDays / asked).coerceAtMost(1.0)
        }
        return if (scheduled == 0) null else done.toDouble() / scheduled
    }

    /**
     * A weekly habit's week so far: days done and the target, or null for a habit with days.
     * Done days count once however many check-ins they had.
     */
    fun week(today: LocalDate): Pair<Int, Int>? {
        val s = habit.scheduleOn(today) as? Schedule.PerWeek ?: return null
        return doneInWeek(today) to s.times
    }

    /**
     * Of the last [weeks] weeks, how many met a weekly target, and how many there were. This week
     * counts once it has met the target (until then the window ends last week); weeks before the
     * habit was added don't count.
     */
    fun weeksMet(
        today: LocalDate,
        weeks: Int = 4,
    ): Pair<Int, Int> {
        val current = weekStart(today)
        val last = if (weekMet(current)) current else current.minusWeeks(1)
        val counted =
            (0 until weeks)
                .map { last.minusWeeks(it.toLong()) }
                .filter { !it.plusDays(6).isBefore(created) }
        return counted.count { weekMet(it) } to counted.size
    }

    /** On Today: due, or done today. A weekly habit whose week is met drops off until next week. */
    fun onToday(today: LocalDate): Boolean = done(today) || due(today)

    /** [weeks] columns of Monday-to-Sunday days, the last holding [today]. */
    fun grid(
        today: LocalDate,
        weeks: Int = 13,
    ): List<List<Pair<LocalDate, Cell>>> {
        val first = weekStart(today).minusWeeks(weeks - 1L)
        return (0 until weeks).map { w ->
            (0L..6).map { d ->
                val date = first.plusWeeks(w.toLong()).plusDays(d)
                date to
                    when {
                        date.isAfter(today) -> Cell.Future
                        date.isBefore(created) -> Cell.Before
                        done(date) -> Cell.Done
                        habit.scheduleOn(date) is Schedule.PerWeek -> Cell.Off
                        !scheduled(date) -> Cell.Off
                        date == today -> Cell.Future
                        else -> Cell.Missed
                    }
            }
        }
    }
}
