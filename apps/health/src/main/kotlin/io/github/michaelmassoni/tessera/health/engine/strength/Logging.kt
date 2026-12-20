package io.github.michaelmassoni.tessera.health.engine.strength

/** The Previous column: the same exercise's sets in the last workout that had it. */
object Previous {
    /** The exercise's sets in the newest of [history] (newest first) that has it, or empty. */
    fun sets(
        history: List<Session>,
        exerciseId: String,
    ): List<WorkSet> =
        history.firstNotNullOfOrNull { s -> s.exercises.firstOrNull { it.exerciseId == exerciseId && it.sets.isNotEmpty() } }?.sets
            ?: emptyList()

    /**
     * For each of [sets], the previous set at the same position: warm-ups are matched with warm-ups,
     * and every other set with the other sets, by count.
     */
    fun match(
        previous: List<WorkSet>,
        sets: List<WorkSet>,
    ): List<WorkSet?> {
        val warmups = previous.filter { it.type == SetType.Warmup }
        val working = previous.filter { it.type != SetType.Warmup }
        var w = 0
        var n = 0
        return sets.map { if (it.type == SetType.Warmup) warmups.getOrNull(w++) else working.getOrNull(n++) }
    }

    /**
     * The hint for each set's empty fields: the previous set at its position, else the routine's
     * planned set, else the set before it (typed or hinted), as Add set copies the last one.
     */
    fun hints(
        previous: List<WorkSet>,
        entry: ExerciseEntry,
    ): List<WorkSet?> {
        val matched = match(previous, entry.sets)
        val result = ArrayList<WorkSet?>(entry.sets.size)
        entry.sets.forEachIndexed { i, set ->
            val before = if (i > 0) entry.sets[i - 1].orHint(result[i - 1]) else null
            result +=
                matched[i] ?: entry.plan.getOrNull(i)?.takeIf { it.kg != null || it.reps != null || it.seconds != null } ?: before?.let {
                    WorkSet(kg = it.kg, reps = it.reps, seconds = it.seconds, km = it.km)
                }
        }
        return result
    }
}

/** Changes to the workout in progress. Each returns the new state; the caller saves it. */
object Logging {
    fun empty(
        id: String,
        title: String,
        now: Long,
    ): ActiveSession = ActiveSession(id = id, title = title, start = now)

    /** A workout from [routine]: its exercises, rests and notes, with its sets as plans and hints. */
    fun fromRoutine(
        id: String,
        routine: Routine,
        now: Long,
    ): ActiveSession =
        ActiveSession(
            id = id,
            title = routine.name,
            start = now,
            routineId = routine.id,
            exercises =
                routine.exercises.map { e ->
                    e.copy(sets = e.sets.map { WorkSet(type = it.type) }.ifEmpty { listOf(WorkSet()) }, plan = e.sets)
                },
        )

    fun ActiveSession.update(
        exercise: Int,
        change: (ExerciseEntry) -> ExerciseEntry,
    ): ActiveSession = copy(exercises = exercises.mapIndexed { i, e -> if (i == exercise) change(e) else e })

    fun ActiveSession.setSet(
        exercise: Int,
        set: Int,
        value: WorkSet,
    ): ActiveSession = update(exercise) { e -> e.copy(sets = e.sets.mapIndexed { i, s -> if (i == set) value else s }) }

    fun ActiveSession.addExercises(
        ids: List<String>,
        rest: Int,
    ): ActiveSession =
        copy(exercises = exercises + ids.map { ExerciseEntry(exerciseId = it, sets = listOf(WorkSet()), restSeconds = rest) })

    fun ActiveSession.addSet(exercise: Int): ActiveSession =
        update(exercise) { e ->
            val type =
                e.sets
                    .lastOrNull()
                    ?.type
                    ?.takeIf { it != SetType.Warmup } ?: SetType.Normal
            e.copy(sets = e.sets + WorkSet(type = type))
        }

    fun ActiveSession.removeSet(
        exercise: Int,
        set: Int,
    ): ActiveSession =
        update(exercise) { e ->
            e.copy(
                sets = e.sets.filterIndexed { i, _ -> i != set },
                plan =
                    e.plan.filterIndexed { i, _ ->
                        i !=
                            set
                    },
            )
        }

    fun ActiveSession.removeExercise(exercise: Int): ActiveSession =
        copy(
            exercises =
                Supersets.tidy(
                    exercises.filterIndexed { i, _ ->
                        i !=
                            exercise
                    },
                ),
        )

    fun ActiveSession.moveExercise(
        exercise: Int,
        by: Int,
    ): ActiveSession = copy(exercises = exercises.moveBy(exercise, by))

    fun ActiveSession.replaceExercise(
        exercise: Int,
        id: String,
    ): ActiveSession = update(exercise) { e -> e.copy(exerciseId = id, sets = e.sets.map { WorkSet(type = it.type) }, plan = emptyList()) }

    /**
     * Ticks or unticks a set. Ticking fills its empty fields from [hint]; a set with nothing to log
     * stays unticked (returns null). Ticking starts the rest timer, unless the next set is a drop set.
     */
    fun ActiveSession.tick(
        exercise: Int,
        set: Int,
        hint: WorkSet?,
        kind: ExerciseKind,
        now: Long,
    ): ActiveSession? {
        val entry = exercises.getOrNull(exercise) ?: return null
        val current = entry.sets.getOrNull(set) ?: return null
        if (current.done) return setSet(exercise, set, current.copy(done = false))
        val filled = current.orHint(hint).copy(done = true)
        if (!filled.filled(kind)) return null
        val next = setSet(exercise, set, filled)
        val nextIsDrop = entry.sets.getOrNull(set + 1)?.type == SetType.Drop
        // In a superset the rest comes after the round, not between its exercises.
        val rests = entry.restSeconds > 0 && !nextIsDrop && Supersets.endsRound(exercises, exercise, set)
        return if (rests) next.rest(entry.restSeconds, now) else next
    }

    fun ActiveSession.rest(
        seconds: Int,
        now: Long,
    ): ActiveSession = copy(restUntil = now + seconds * 1000L, restTotal = seconds)

    /** −15 s or +15 s on the rest timer; at or past zero it ends. */
    fun ActiveSession.adjustRest(
        bySeconds: Int,
        now: Long,
    ): ActiveSession {
        val until = (restUntil ?: return this) + bySeconds * 1000L
        return if (until <= now) skipRest() else copy(restUntil = until, restTotal = (restTotal + bySeconds).coerceAtLeast(1))
    }

    fun ActiveSession.skipRest(): ActiveSession = copy(restUntil = null, restTotal = 0)

    /** Sets with something typed in them but not ticked: Finish asks before dropping them. */
    fun ActiveSession.untickedWithValues(): Int =
        exercises.sumOf { e -> e.sets.count { !it.done && (it.kg != null || it.reps != null || it.seconds != null || it.km != null) } }

    /** The set to do next: the first unticked one in the order they're done (supersets in rounds), as (exercise, set); null when all are ticked. */
    fun ActiveSession.current(): Pair<Int, Int>? = Supersets.order(exercises).firstOrNull { (i, j) -> !exercises[i].sets[j].done }

    fun ActiveSession.doneSets(): Int = exercises.sumOf { e -> e.sets.count { it.done } }

    /** The workout to keep: ticked sets only, exercises with none dropped, notes moved over. */
    fun ActiveSession.finish(
        end: Long,
        title: String = this.title,
        note: String = "",
        start: Long = this.start,
    ): Session =
        Session(
            id = id,
            title = title.ifBlank { this.title },
            start = start,
            end = end.coerceAtLeast(start),
            note = note,
            routineId = routineId,
            exercises =
                Supersets.tidy(
                    exercises.mapNotNull { e ->
                        val done = e.sets.filter { it.done }
                        if (done.isEmpty()) {
                            null
                        } else {
                            ExerciseEntry(
                                exerciseId = e.exerciseId,
                                sets = done,
                                restSeconds = e.restSeconds,
                                workoutNote = e.workoutNote,
                                superset = e.superset,
                            )
                        }
                    },
                ),
        )

    /** A finished workout opened for editing: no timer, and every set stays ticked. */
    fun Session.edit(): ActiveSession = ActiveSession(id = id, title = title, start = start, routineId = routineId, exercises = exercises)
}

object Routines {
    /**
     * Whether the workout [active] (as it stands, before Finish drops unticked sets) changed [routine]'s
     * exercises, how many sets each has, or a rest.
     */
    fun changed(
        routine: Routine,
        active: ActiveSession,
    ): Boolean =
        routine.exercises.map { listOf(it.exerciseId, it.sets.size, it.restSeconds, it.superset) } !=
            active.exercises.map { listOf(it.exerciseId, it.sets.size, it.restSeconds, it.superset) }

    /**
     * [routine] made from the workout [active]: its exercises (one skipped stays; one removed goes), sets and
     * rests as the plan. A set's values are what was logged, or else what the routine planned; notes stay.
     */
    fun updated(
        routine: Routine,
        active: ActiveSession,
    ): Routine {
        val old = routine.exercises.associateBy { it.exerciseId }
        return routine.copy(
            exercises =
                active.exercises.map { e ->
                    val plan = e.plan.ifEmpty { old[e.exerciseId]?.sets.orEmpty() }
                    ExerciseEntry(
                        exerciseId = e.exerciseId,
                        sets =
                            e.sets.mapIndexed { i, s ->
                                val logged = s.kg != null || s.reps != null || s.seconds != null || s.km != null
                                (if (logged) s else plan.getOrNull(i)?.copy(type = s.type) ?: WorkSet(type = s.type)).copy(done = false)
                            },
                        restSeconds = e.restSeconds,
                        note = old[e.exerciseId]?.note ?: e.note,
                        superset = e.superset,
                    )
                },
        )
    }

    fun Routine.update(
        exercise: Int,
        change: (ExerciseEntry) -> ExerciseEntry,
    ): Routine = copy(exercises = exercises.mapIndexed { i, e -> if (i == exercise) change(e) else e })
}

/** [this] with the item at [index] moved [by] places, within bounds. */
fun <T> List<T>.moveBy(
    index: Int,
    by: Int,
): List<T> {
    val target = (index + by).coerceIn(0, lastIndex)
    if (index !in indices || target == index) return this
    return toMutableList().apply { add(target, removeAt(index)) }
}
