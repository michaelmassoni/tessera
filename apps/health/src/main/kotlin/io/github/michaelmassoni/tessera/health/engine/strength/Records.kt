package io.github.michaelmassoni.tessera.health.engine.strength

/** The records an exercise keeps (docs/health.md, Strength workouts, Exercise types). */
enum class RecordType(
    /** Whether a lower value is better (pace). */
    val lowerIsBetter: Boolean = false,
    /** Whether it's a whole workout's (checked at Finish) rather than one set's. */
    val session: Boolean = false,
) {
    HeaviestWeight,
    OneRepMax,
    SetVolume,
    SessionVolume(session = true),
    MostReps,
    SessionReps(session = true),
    LongestTime,
    LongestDistance,
    BestPace(lowerIsBetter = true),
}

/** A record broken: [value] is kg, kg, kg, kg, reps, reps, seconds, km or seconds per km. */
data class Record(
    val type: RecordType,
    val value: Double,
)

object Records {
    private const val EPSILON = 1e-6
    private const val MAX_1RM_REPS = 12

    fun types(kind: ExerciseKind): List<RecordType> =
        when (kind) {
            ExerciseKind.Weight -> listOf(RecordType.HeaviestWeight, RecordType.OneRepMax, RecordType.SetVolume, RecordType.SessionVolume)
            ExerciseKind.Reps -> listOf(RecordType.MostReps, RecordType.SessionReps)
            ExerciseKind.Weighted -> listOf(RecordType.HeaviestWeight, RecordType.MostReps)
            ExerciseKind.Assisted -> listOf(RecordType.MostReps)
            ExerciseKind.Duration -> listOf(RecordType.LongestTime)
            ExerciseKind.Distance -> listOf(RecordType.LongestDistance, RecordType.LongestTime, RecordType.BestPace)
        }

    /** Epley's estimate from 1 to 12 reps; null past that or without weight. */
    fun oneRepMax(set: WorkSet): Double? {
        val kg = set.kg?.takeIf { it > 0 } ?: return null
        val reps = set.reps ?: return null
        return when (reps) {
            1 -> kg
            in 2..MAX_1RM_REPS -> kg * (1 + reps / 30.0)
            else -> null
        }
    }

    /** kg × reps, for the kinds that lift a weight; warm-ups and unticked sets add nothing. */
    fun volume(
        set: WorkSet,
        kind: ExerciseKind,
    ): Double =
        if (!set.done || set.type == SetType.Warmup || !(kind == ExerciseKind.Weight || kind == ExerciseKind.Weighted)) {
            0.0
        } else {
            (set.kg ?: 0.0) * (set.reps ?: 0)
        }

    fun volume(
        entries: List<ExerciseEntry>,
        library: Library,
    ): Double = entries.sumOf { e -> e.sets.sumOf { volume(it, library.of(e.exerciseId).kind) } }

    /** One set's value for a set record type, or null if it has none. */
    fun setValue(
        type: RecordType,
        set: WorkSet,
    ): Double? {
        val value =
            when (type) {
                RecordType.HeaviestWeight -> set.kg
                RecordType.OneRepMax -> oneRepMax(set)
                RecordType.SetVolume -> set.kg?.let { it * (set.reps ?: 0) }
                RecordType.MostReps -> set.reps?.toDouble()
                RecordType.LongestTime -> set.seconds?.toDouble()
                RecordType.LongestDistance -> set.km
                RecordType.BestPace -> if ((set.km ?: 0.0) > 0 && (set.seconds ?: 0) > 0) set.seconds!! / set.km!! else null
                RecordType.SessionVolume, RecordType.SessionReps -> null
            }
        return value?.takeIf { it > 0 }
    }

    /** A workout's value for a session record type, from its ticked working sets. */
    fun sessionValue(
        type: RecordType,
        sets: List<WorkSet>,
    ): Double? {
        val counted = sets.filter { it.done && it.type != SetType.Warmup }
        val value =
            when (type) {
                RecordType.SessionVolume -> counted.sumOf { (it.kg ?: 0.0) * (it.reps ?: 0) }
                RecordType.SessionReps -> counted.sumOf { it.reps ?: 0 }.toDouble()
                else -> null
            }
        return value?.takeIf { it > 0 }
    }

    private fun better(
        type: RecordType,
        value: Double,
        best: Double?,
    ): Boolean = best != null && if (type.lowerIsBetter) value < best - EPSILON else value > best + EPSILON

    private fun pick(
        type: RecordType,
        a: Double?,
        b: Double?,
    ): Double? =
        when {
            a == null -> b
            b == null -> a
            type.lowerIsBetter -> minOf(a, b)
            else -> maxOf(a, b)
        }

    /** The exercise's bests in [history], by type; a type with no value yet is missing. */
    fun bests(
        history: List<Session>,
        exerciseId: String,
        kind: ExerciseKind,
    ): Map<RecordType, Double> {
        val result = mutableMapOf<RecordType, Double>()
        for (session in history) {
            for (entry in session.exercises.filter { it.exerciseId == exerciseId }) {
                for (type in types(kind)) {
                    val value =
                        if (type.session) {
                            sessionValue(type, entry.sets)
                        } else {
                            entry.sets.filter { it.done && it.type != SetType.Warmup }.mapNotNull { setValue(type, it) }.let { values ->
                                values.reduceOrNull { a, b -> pick(type, a, b)!! }
                            }
                        }
                    pick(type, result[type], value)?.let { result[type] = it }
                }
            }
        }
        return result
    }

    /**
     * The set records each ticked set of [sets] broke, in order, against [bests] from earlier
     * workouts and the sets ticked before it. A type with no earlier best isn't a record: an
     * exercise's first workout sets its bests quietly.
     */
    fun live(
        bests: Map<RecordType, Double>,
        sets: List<WorkSet>,
        kind: ExerciseKind,
    ): List<List<Record>> {
        val running = bests.toMutableMap()
        return sets.map { set ->
            if (!set.done || set.type == SetType.Warmup) return@map emptyList()
            types(kind).filterNot { it.session }.mapNotNull { type ->
                val value = setValue(type, set) ?: return@mapNotNull null
                val before = running[type] ?: return@mapNotNull null
                if (better(type, value, before)) running[type] = value
                if (better(type, value, before)) Record(type, value) else null
            }
        }
    }

    /** Every record a finished exercise entry broke (set and session ones), best value per type. */
    fun broken(
        bests: Map<RecordType, Double>,
        sets: List<WorkSet>,
        kind: ExerciseKind,
    ): List<Record> {
        val fromSets =
            live(bests, sets, kind).flatten().groupBy { it.type }.map { (type, records) ->
                Record(type, records.map { it.value }.reduce { a, b -> pick(type, a, b)!! })
            }
        val fromSession =
            types(kind).filter { it.session }.mapNotNull { type ->
                val value = sessionValue(type, sets) ?: return@mapNotNull null
                if (better(type, value, bests[type])) Record(type, value) else null
            }
        return (fromSets + fromSession).sortedBy { it.type.ordinal }
    }

    /** Each workout's best for [type] (its session value for a session type), oldest first, as (start, value). */
    fun perSession(
        history: List<Session>,
        exerciseId: String,
        type: RecordType,
    ): List<Pair<Long, Double>> =
        history
            .mapNotNull { s ->
                val sets = s.exercises.filter { it.exerciseId == exerciseId }.flatMap { it.sets }
                if (sets.isEmpty()) return@mapNotNull null
                val value =
                    if (type.session) {
                        sessionValue(type, sets)
                    } else {
                        sets.filter { it.done && it.type != SetType.Warmup }.mapNotNull { setValue(type, it) }.reduceOrNull {
                            a,
                            b,
                            ->
                            pick(type, a, b)!!
                        }
                    }
                value?.let { s.start to it }
            }.sortedBy { it.first }

    /** The heaviest weight lifted for each number of reps, fewest reps first. */
    fun setRecords(
        history: List<Session>,
        exerciseId: String,
    ): List<Pair<Int, Double>> =
        history
            .asSequence()
            .flatMap { s ->
                s.exercises
                    .asSequence()
                    .filter { it.exerciseId == exerciseId }
                    .flatMap { it.sets.asSequence() }
            }.filter { it.done && it.type != SetType.Warmup && (it.reps ?: 0) > 0 && (it.kg ?: 0.0) > 0 }
            .groupBy { it.reps!! }
            .map { (reps, sets) -> reps to sets.maxOf { it.kg!! } }
            .sortedBy { it.first }
}
