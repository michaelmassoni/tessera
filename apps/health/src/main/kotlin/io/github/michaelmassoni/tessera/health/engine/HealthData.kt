package io.github.michaelmassoni.tessera.health.engine

import kotlinx.serialization.Serializable
import java.time.LocalDate

/** Goals and preferences. */
@Serializable
data class Prefs(
    val stepGoal: Int = 8_000,
    /** Sleep goal in minutes. */
    val sleepGoal: Int = 480,
    /** Null until chosen: then from the phone's country. */
    val units: Units? = null,
    /** Count steps with the phone's own sensor. Null until decided (on when nothing else writes steps). */
    val countSteps: Boolean? = null,
    /** Tiles the user removed from Today, by key; a metric with new data doesn't come back on its own. */
    val hidden: Set<String> = emptySet(),
    /** Today's tiles in order with their sizes; null for the default (docs/health.md, Tiles). */
    val dashboard: List<TileSpec>? = null,
    /** A notification on Monday morning that opens last week's summary (docs/health.md, Weekly summary). */
    val weeklySummary: Boolean = true,
    /** A daily reminder to log a weight, and its time in minutes after midnight (docs/health.md, Weight reminder). */
    val weightReminder: Boolean = false,
    val weightReminderAt: Int = WeightReminders.DEFAULT_TIME,
)

/** Everything in Health's own file (docs/health.md, Data): what Health Connect has no type for. */
@Serializable
data class HealthData(
    val habits: List<Habit> = emptyList(),
    val checkIns: List<CheckIn> = emptyList(),
    val customTypes: List<CustomType> = emptyList(),
    val customEntries: List<CustomEntry> = emptyList(),
    val prefs: Prefs = Prefs(),
    /** The workout running now, if any. */
    val workout: ActiveWorkout? = null,
) {
    fun habit(id: String): Habit? = habits.firstOrNull { it.id == id }

    fun customType(id: String): CustomType? = customTypes.firstOrNull { it.id == id }

    /** Adds [delta] check-ins for [habitId] on [date] (a negative one takes them back; never below zero). */
    fun checkIn(
        habitId: String,
        date: LocalDate,
        delta: Int,
    ): HealthData {
        val day = date.toEpochDay()
        val current = checkIns.firstOrNull { it.habitId == habitId && it.day == day }
        val count = ((current?.count ?: 0) + delta).coerceAtLeast(0)
        val rest = checkIns.filterNot { it.habitId == habitId && it.day == day }
        return copy(checkIns = if (count == 0) rest else rest + CheckIn(habitId, day, count, current?.note.orEmpty()))
    }

    fun saveHabit(habit: Habit): HealthData =
        copy(habits = if (habits.any { it.id == habit.id }) habits.map { if (it.id == habit.id) habit else it } else habits + habit)

    fun deleteHabit(id: String): HealthData =
        copy(habits = habits.filterNot { it.id == id }, checkIns = checkIns.filterNot { it.habitId == id })

    fun saveCustomType(type: CustomType): HealthData {
        val exists = customTypes.any { it.id == type.id }
        return copy(customTypes = if (exists) customTypes.map { if (it.id == type.id) type else it } else customTypes + type)
    }

    fun deleteCustomType(id: String): HealthData =
        copy(customTypes = customTypes.filterNot { it.id == id }, customEntries = customEntries.filterNot { it.typeId == id })

    fun saveEntry(entry: CustomEntry): HealthData = copy(customEntries = customEntries.filterNot { it.id == entry.id } + entry)

    fun deleteEntry(id: String): HealthData = copy(customEntries = customEntries.filterNot { it.id == id })

    /** A custom measurement's entries as a series. */
    fun customSeries(typeId: String): Series {
        val readings =
            customEntries
                .filter { it.typeId == typeId }
                .map { Reading(it.id, it.time, it.time, it.offset, it.value, clientId = it.id) }
                .sortedByDescending { it.start }
        return Series(Summaries.daily(readings, Kind.Reading), readings)
    }
}
