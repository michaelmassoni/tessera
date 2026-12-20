package io.github.michaelmassoni.tessera.health.engine.strength

/**
 * Supersets (docs/health.md, Supersets): exercises sharing [ExerciseEntry.superset] are done in rounds,
 * set 1 of each, then set 2 of each, with the rest after the round. These work on a workout's or a
 * routine's exercises alike.
 */
object Supersets {
    /** [exercises] with [a] in a superset with [b]: [b]'s, else [a]'s, else a new one. */
    fun join(
        exercises: List<ExerciseEntry>,
        a: Int,
        b: Int,
    ): List<ExerciseEntry> {
        if (a == b || a !in exercises.indices || b !in exercises.indices) return exercises
        val group = exercises[b].superset ?: exercises[a].superset ?: ((exercises.mapNotNull { it.superset }.maxOrNull() ?: 0) + 1)
        return tidy(exercises.mapIndexed { i, e -> if (i == a || i == b) e.copy(superset = group) else e })
    }

    /** [exercises] with [index] out of its superset; a superset left with one exercise ends. */
    fun leave(
        exercises: List<ExerciseEntry>,
        index: Int,
    ): List<ExerciseEntry> = tidy(exercises.mapIndexed { i, e -> if (i == index) e.copy(superset = null) else e })

    /** Ends supersets with fewer than two exercises (after one is removed, or dropped at Finish). */
    fun tidy(exercises: List<ExerciseEntry>): List<ExerciseEntry> {
        val sizes = exercises.mapNotNull { it.superset }.groupingBy { it }.eachCount()
        return exercises.map { e -> if (e.superset != null && (sizes[e.superset] ?: 0) < 2) e.copy(superset = null) else e }
    }

    /** Each superset's number as shown ("Superset 1"), in the order they first appear. */
    fun numbers(exercises: List<ExerciseEntry>): Map<Int, Int> =
        exercises
            .mapNotNull { it.superset }
            .distinct()
            .withIndex()
            .associate { (i, group) -> group to i + 1 }

    /**
     * Every set as (exercise, set) in the order they're done: an exercise's sets in turn, but a superset's
     * in rounds, where its first exercise is.
     */
    fun order(exercises: List<ExerciseEntry>): List<Pair<Int, Int>> {
        val seen = mutableSetOf<Int>()
        val result = mutableListOf<Pair<Int, Int>>()
        exercises.forEachIndexed { i, e ->
            val group = e.superset
            if (group == null) {
                e.sets.indices.forEach { result += i to it }
            } else if (seen.add(group)) {
                val members = exercises.indices.filter { exercises[it].superset == group }
                val rounds = members.maxOf { exercises[it].sets.size }
                for (round in 0 until rounds) {
                    members.filter { round < exercises[it].sets.size }.forEach { result += it to round }
                }
            }
        }
        return result
    }

    /** Whether ticking set [set] of [exercise] ends a round: not when the next set is another exercise's in the same round. */
    fun endsRound(
        exercises: List<ExerciseEntry>,
        exercise: Int,
        set: Int,
    ): Boolean {
        val group = exercises.getOrNull(exercise)?.superset ?: return true
        val order = order(exercises)
        val next = order.getOrNull(order.indexOf(exercise to set) + 1) ?: return true
        return !(exercises[next.first].superset == group && next.second == set)
    }
}
