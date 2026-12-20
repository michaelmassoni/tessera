package io.github.michaelmassoni.tessera.health.engine.strength

import io.github.michaelmassoni.tessera.health.engine.WeightUnit
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** What an exercise logs, and so which records it has (docs/health.md, Strength workouts). */
@Serializable
enum class ExerciseKind {
    @SerialName("weight")
    Weight,

    @SerialName("reps")
    Reps,

    @SerialName("weighted")
    Weighted,

    @SerialName("assisted")
    Assisted,

    @SerialName("duration")
    Duration,

    @SerialName("distance")
    Distance,
    ;

    val weight: Boolean get() = this == Weight || this == Weighted || this == Assisted
    val reps: Boolean get() = this == Weight || this == Reps || this == Weighted || this == Assisted
    val time: Boolean get() = this == Duration || this == Distance
    val distance: Boolean get() = this == Distance
}

/**
 * An exercise: one of the library's (free-exercise-db, in assets) or one the user made ([custom]).
 * [equipment] and the muscles keep the library's words, which the UI translates.
 */
@Serializable
data class Exercise(
    val id: String,
    val name: String,
    val equipment: String = "body only",
    val primary: List<String> = emptyList(),
    val secondary: List<String> = emptyList(),
    val kind: ExerciseKind = ExerciseKind.Weight,
    val image: Boolean = false,
    val custom: Boolean = false,
)

@Serializable
enum class SetType { Normal, Warmup, Drop, Failure }

/**
 * One set. Weights are kg ([kg] is the added weight for weighted bodyweight, the help for assisted),
 * [km] is distance. In a workout in progress, null means the field is empty and its hint applies.
 */
@Serializable
data class WorkSet(
    val type: SetType = SetType.Normal,
    val kg: Double? = null,
    val reps: Int? = null,
    val seconds: Int? = null,
    val km: Double? = null,
    val done: Boolean = false,
) {
    /** Whether the set has anything in it to log for [kind]. */
    fun filled(kind: ExerciseKind): Boolean =
        when {
            kind.reps -> (reps ?: 0) > 0
            kind.distance -> (km ?: 0.0) > 0 || (seconds ?: 0) > 0
            else -> (seconds ?: 0) > 0
        }

    /** This set with its empty fields taken from [hint]. */
    fun orHint(hint: WorkSet?): WorkSet =
        if (hint == null) {
            this
        } else {
            copy(kg = kg ?: hint.kg, reps = reps ?: hint.reps, seconds = seconds ?: hint.seconds, km = km ?: hint.km)
        }
}

/**
 * An exercise in a routine, a workout in progress or a finished one. [note] is the routine's note
 * (shown pinned) in a routine and a workout in progress, the workout's own in a finished one;
 * [plan] is the routine's sets, kept in a workout in progress for its hints.
 */
@Serializable
data class ExerciseEntry(
    val exerciseId: String,
    val sets: List<WorkSet> = emptyList(),
    val restSeconds: Int = 0,
    val note: String = "",
    val workoutNote: String = "",
    val plan: List<WorkSet> = emptyList(),
    /** Exercises with the same number are a superset: done in rounds, one set of each, resting after the round. */
    val superset: Int? = null,
)

@Serializable
data class Routine(
    val id: String,
    val name: String,
    val exercises: List<ExerciseEntry> = emptyList(),
)

/** A finished workout. Only ticked sets are kept. */
@Serializable
data class Session(
    val id: String,
    val title: String,
    val start: Long,
    val end: Long,
    val note: String = "",
    val routineId: String? = null,
    val exercises: List<ExerciseEntry> = emptyList(),
)

/** The strength workout in progress, saved on each change. [restUntil] is when the rest timer ends. */
@Serializable
data class ActiveSession(
    val id: String,
    val title: String,
    val start: Long,
    val routineId: String? = null,
    val exercises: List<ExerciseEntry> = emptyList(),
    val restUntil: Long? = null,
    val restTotal: Int = 0,
)

@Serializable
data class StrengthSettings(
    val unit: WeightUnit = WeightUnit.Kilograms,
    val defaultRest: Int = 0,
    val recordSound: Boolean = true,
)

/** Everything in `strength.json` (data/StrengthStore.kt). */
@Serializable
data class StrengthData(
    val custom: List<Exercise> = emptyList(),
    /** Library exercises the user renamed (imports from Hevy keep Hevy's names), by id. */
    val names: Map<String, String> = emptyMap(),
    val routines: List<Routine> = emptyList(),
    /** Newest first. */
    val sessions: List<Session> = emptyList(),
    val active: ActiveSession? = null,
    val settings: StrengthSettings = StrengthSettings(),
)
