package io.github.michaelmassoni.tessera.health.engine.strength

import kotlinx.serialization.json.Json

/**
 * Every exercise the user can pick: the bundled library ([builtIn], from `assets/exercises.json`)
 * under the user's names for them, then the user's own.
 */
class Library(
    builtIn: List<Exercise>,
    custom: List<Exercise> = emptyList(),
    names: Map<String, String> = emptyMap(),
) {
    val all: List<Exercise> =
        (builtIn.map { e -> names[e.id]?.let { e.copy(name = it) } ?: e } + custom)
            .sortedBy { it.name.lowercase() }

    private val byId = all.associateBy { it.id }

    operator fun get(id: String): Exercise? = byId[id]

    /** The exercise, or a stand-in if it was deleted: history never loses its name. */
    fun of(id: String): Exercise = byId[id] ?: Exercise(id = id, name = id.substringAfter(':').replace('_', ' '))

    /** Exercises whose name has every word of [query], in [all]'s order. */
    fun search(
        query: String,
        equipment: String? = null,
        muscle: String? = null,
    ): List<Exercise> {
        val words = query.lowercase().split(' ', '-', '(', ')').filter { it.isNotBlank() }
        return all.filter { e ->
            val name = e.name.lowercase()
            words.all { name.contains(it) } &&
                (equipment == null || e.equipment == equipment) &&
                (muscle == null || muscle in e.primary)
        }
    }

    /** Exercises used in [sessions] (newest first), most recent first. */
    fun recent(sessions: List<Session>): List<Exercise> =
        sessions
            .asSequence()
            .flatMap { s -> s.exercises.asSequence().map { it.exerciseId } }
            .distinct()
            .mapNotNull { byId[it] }
            .toList()

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): List<Exercise> = json.decodeFromString(text)

        /** The library's equipment words, in the order the picker's chips show them. */
        val EQUIPMENT =
            listOf(
                "barbell",
                "dumbbell",
                "machine",
                "cable",
                "kettlebells",
                "bands",
                "body only",
                "e-z curl bar",
                "medicine ball",
                "exercise ball",
                "foam roll",
                "other",
            )

        /** The library's muscle words, in the order the picker's chips show them. */
        val MUSCLES =
            listOf(
                "chest",
                "shoulders",
                "biceps",
                "triceps",
                "forearms",
                "lats",
                "middle back",
                "lower back",
                "traps",
                "neck",
                "abdominals",
                "quadriceps",
                "hamstrings",
                "glutes",
                "calves",
                "adductors",
                "abductors",
            )

        /** An id for a new exercise the user makes, unlike any library id (which have no colon). */
        fun customId(
            name: String,
            taken: Set<String>,
        ): String {
            val base =
                "custom:" +
                    name
                        .trim()
                        .lowercase()
                        .replace(Regex("[^a-z0-9]+"), "_")
                        .trim('_')
                        .ifEmpty { "exercise" }
            if (base !in taken) return base
            return generateSequence(2) { it + 1 }.map { "${base}_$it" }.first { it !in taken }
        }
    }
}
