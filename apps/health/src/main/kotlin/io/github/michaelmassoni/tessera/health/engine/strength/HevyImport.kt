package io.github.michaelmassoni.tessera.health.engine.strength

import io.github.michaelmassoni.tessera.health.engine.Units
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What an import from Hevy adds: new workouts, new exercises and names for library ones. */
data class HevyResult(
    val sessions: List<Session>,
    val exercises: List<Exercise>,
    val names: Map<String, String>,
    /** Workouts already in the history (same start time), left out. */
    val skipped: Int,
)

/**
 * Hevy's workout export, a CSV (docs/health.md, Import from Hevy). Columns are found by name, so a
 * file in pounds or miles, or with columns added, still reads.
 */
object HevyImport {
    private val DATE = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH)
    private const val KM_PER_MILE = 1.609344

    /** Hevy's names for library exercises (assets/exercises.json ids). */
    val NAMES =
        mapOf(
            "Back Extension (Hyperextension)" to "Hyperextensions_Back_Extensions",
            "Bench Press (Barbell)" to "Barbell_Bench_Press_-_Medium_Grip",
            "Bench Press (Dumbbell)" to "Dumbbell_Bench_Press",
            "Bench Press (Smith Machine)" to "Smith_Machine_Bench_Press",
            "Bent Over Row (Barbell)" to "Bent_Over_Barbell_Row",
            "Bent Over Row (Dumbbell)" to "Bent_Over_Two-Dumbbell_Row",
            "Bicep Curl (Barbell)" to "Barbell_Curl",
            "Bicep Curl (Cable)" to "Standing_Biceps_Cable_Curl",
            "Bicep Curl (Dumbbell)" to "Dumbbell_Bicep_Curl",
            "Bulgarian Split Squat" to "Split_Squat_with_Dumbbells",
            "Calf Press (Machine)" to "Calf_Press",
            "Chest Dip" to "Dips_-_Chest_Version",
            "Chest Fly (Dumbbell)" to "Dumbbell_Flyes",
            "Chest Press (Machine)" to "Leverage_Chest_Press",
            "Chin Up" to "Chin-Up",
            "Crunch" to "Crunches",
            "Cycling" to "Bicycling",
            "Deadlift (Barbell)" to "Barbell_Deadlift",
            "Deadlift (Trap bar)" to "Trap_Bar_Deadlift",
            "Face Pull" to "Face_Pull",
            "Front Raise (Dumbbell)" to "Front_Dumbbell_Raise",
            "Front Squat (Barbell)" to "Front_Barbell_Squat",
            "Glute Bridge (Barbell)" to "Barbell_Glute_Bridge",
            "Goblet Squat" to "Goblet_Squat",
            "Hack Squat (Machine)" to "Hack_Squat",
            "Hammer Curl (Dumbbell)" to "Hammer_Curls",
            "Hip Thrust (Barbell)" to "Barbell_Hip_Thrust",
            "Incline Bench Press (Barbell)" to "Barbell_Incline_Bench_Press_-_Medium_Grip",
            "Incline Bench Press (Dumbbell)" to "Incline_Dumbbell_Press",
            "Lat Pulldown (Cable)" to "Wide-Grip_Lat_Pulldown",
            "Lateral Raise (Cable)" to "Cable_Seated_Lateral_Raise",
            "Lateral Raise (Dumbbell)" to "Side_Lateral_Raise",
            "Leg Extension (Machine)" to "Leg_Extensions",
            "Leg Press (Machine)" to "Leg_Press",
            "Lunge (Dumbbell)" to "Dumbbell_Lunges",
            "Lying Leg Curl (Machine)" to "Lying_Leg_Curls",
            "Overhead Press (Barbell)" to "Standing_Military_Press",
            "Overhead Press (Dumbbell)" to "Dumbbell_Shoulder_Press",
            "Plank" to "Plank",
            "Preacher Curl (Barbell)" to "Preacher_Curl",
            "Pull Up" to "Pullups",
            "Pull Up (Assisted)" to "Band_Assisted_Pull-Up",
            "Pull Up (Weighted)" to "Weighted_Pull_Ups",
            "Push Up" to "Pushups",
            "Romanian Deadlift (Barbell)" to "Romanian_Deadlift",
            "Romanian Deadlift (Dumbbell)" to "Stiff-Legged_Dumbbell_Deadlift",
            "Running" to "Running_Outdoor",
            "Seated Cable Row - V Grip (Cable)" to "Seated_Cable_Rows",
            "Seated Leg Curl (Machine)" to "Seated_Leg_Curl",
            "Shoulder Press (Dumbbell)" to "Dumbbell_Shoulder_Press",
            "Shrug (Barbell)" to "Barbell_Shrug",
            "Shrug (Dumbbell)" to "Dumbbell_Shrug",
            "Skullcrusher (Barbell)" to "EZ-Bar_Skullcrusher",
            "Spider Curl (Barbell)" to "Spider_Curl",
            "Squat (Barbell)" to "Barbell_Squat",
            "Straight Arm Lat Pulldown (Cable)" to "Straight-Arm_Pulldown",
            "Treadmill" to "Running_Treadmill",
            "Triceps Dip" to "Dips_-_Triceps_Version",
            "Triceps Pushdown" to "Triceps_Pushdown",
            "Triceps Rope Pushdown" to "Triceps_Pushdown_-_Rope_Attachment",
            "Walking" to "Walking_Outdoor",
        )

    /**
     * Reads [csv] into workouts in [zone], leaving out any that start when one of [existing] does.
     * [library] maps names; titles it doesn't know become new exercises.
     */
    fun parse(
        csv: String,
        library: Library,
        existing: List<Session>,
        zone: ZoneId,
    ): HevyResult {
        val rows = Csv.parse(csv)
        require(rows.isNotEmpty()) { "Empty file" }
        val header = rows.first().map { it.trim().lowercase() }
        val col = { name: String -> header.indexOf(name) }
        val title = col("title")
        val start = col("start_time")
        val exerciseTitle = col("exercise_title")
        require(title >= 0 && start >= 0 && exerciseTitle >= 0) { "Not a Hevy workout export" }
        val end = col("end_time")
        val description = col("description")
        val notes = col("exercise_notes")
        val setType = col("set_type")
        val kg = col("weight_kg")
        val lbs = col("weight_lbs")
        val reps = col("reps")
        val km = col("distance_km")
        val miles = col("distance_miles")
        val duration = col("duration_seconds")
        val superset = col("superset_id")

        fun List<String>.at(i: Int): String = if (i >= 0) getOrNull(i)?.trim().orEmpty() else ""

        fun List<String>.number(i: Int): Double? = at(i).takeIf { it.isNotEmpty() }?.toDoubleOrNull()

        fun time(text: String): Long? =
            runCatching {
                LocalDateTime
                    .parse(text, DATE)
                    .atZone(zone)
                    .toInstant()
                    .toEpochMilli()
            }.getOrNull()

        val taken = existing.map { it.start }.toSet()
        val ids = library.all.map { it.id }.toMutableSet()
        val made = linkedMapOf<String, Exercise>()
        val names = linkedMapOf<String, String>()

        // An unknown title's kind comes from the columns its sets use.
        val data = rows.drop(1).filter { it.size > 1 && it.at(start).isNotEmpty() }
        val usage = data.groupBy { it.at(exerciseTitle) }

        fun exerciseFor(name: String): String {
            NAMES[name]?.takeIf { library[it] != null }?.let { id ->
                if (library.of(id).name != name) names[id] = name
                return id
            }
            library.all.firstOrNull { it.name.equals(name, ignoreCase = true) }?.let { return it.id }
            made[name]?.let { return it.id }
            val sets = usage[name].orEmpty()
            val kind =
                when {
                    name.contains("(Assisted)") -> ExerciseKind.Assisted
                    name.contains("(Weighted)") -> ExerciseKind.Weighted
                    sets.any { (it.number(kg) ?: it.number(lbs) ?: 0.0) > 0 } -> ExerciseKind.Weight
                    sets.any { (it.number(km) ?: it.number(miles) ?: 0.0) > 0 } -> ExerciseKind.Distance
                    sets.any { (it.number(duration) ?: 0.0) > 0 } && sets.none { (it.number(reps) ?: 0.0) > 0 } -> ExerciseKind.Duration
                    else -> ExerciseKind.Reps
                }
            val equipment =
                Regex("\\(([^)]+)\\)$")
                    .find(name)
                    ?.groupValues
                    ?.get(1)
                    ?.lowercase()
                    ?.let(::equipmentOf) ?: "other"
            val id = Library.customId(name, ids)
            ids += id
            made[name] = Exercise(id = id, name = name, equipment = equipment, kind = kind, custom = true)
            return id
        }

        var skipped = 0
        val sessions =
            data.groupBy { it.at(start) to it.at(title) }.mapNotNull { (key, sessionRows) ->
                val begin = time(key.first) ?: return@mapNotNull null
                if (begin in taken) {
                    skipped++
                    return@mapNotNull null
                }
                val first = sessionRows.first()
                val exercises =
                    sessionRows.fold(mutableListOf<Pair<String, MutableList<List<String>>>>()) { acc, row ->
                        val name = row.at(exerciseTitle)
                        if (acc.lastOrNull()?.first == name) acc.last().second += row else acc += name to mutableListOf(row)
                        acc
                    }
                Session(
                    id = "hevy-$begin",
                    title = key.second.ifBlank { "Workout" },
                    start = begin,
                    end = time(first.at(end))?.coerceAtLeast(begin) ?: begin,
                    note = first.at(description),
                    exercises =
                        Supersets.tidy(
                            exercises.map { (name, sets) ->
                                ExerciseEntry(
                                    exerciseId = exerciseFor(name),
                                    workoutNote = sets.first().at(notes),
                                    // Hevy numbers a workout's supersets from 0.
                                    superset =
                                        sets
                                            .first()
                                            .at(superset)
                                            .toIntOrNull()
                                            ?.plus(1),
                                    sets =
                                        sets.map { row ->
                                            WorkSet(
                                                type =
                                                    when (row.at(setType).lowercase()) {
                                                        "warmup" -> SetType.Warmup
                                                        "dropset" -> SetType.Drop
                                                        "failure" -> SetType.Failure
                                                        else -> SetType.Normal
                                                    },
                                                kg = row.number(kg) ?: row.number(lbs)?.let { it * Units.KG_PER_LB },
                                                reps = row.number(reps)?.toInt(),
                                                seconds = row.number(duration)?.toInt(),
                                                km = row.number(km) ?: row.number(miles)?.let { it * KM_PER_MILE },
                                                done = true,
                                            )
                                        },
                                )
                            },
                        ),
                )
            }
        return HevyResult(sessions.sortedByDescending { it.start }, made.values.toList(), names, skipped)
    }

    private fun equipmentOf(word: String): String =
        when (word) {
            "barbell", "trap bar", "smith machine" -> "barbell"
            "dumbbell" -> "dumbbell"
            "cable" -> "cable"
            "machine" -> "machine"
            "band" -> "bands"
            "kettlebell" -> "kettlebells"
            "bodyweight", "assisted", "weighted" -> "body only"
            else -> "other"
        }
}

/** RFC 4180 CSV: quoted fields may hold commas, quotes ("") and line breaks. */
object Csv {
    fun parse(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var i = 0
        val body = text.removePrefix("")
        while (i < body.length) {
            val c = body[i]
            when {
                quoted && c == '"' && body.getOrNull(i + 1) == '"' -> {
                    field.append('"')
                    i++
                }

                c == '"' -> {
                    quoted = !quoted
                }

                !quoted && c == ',' -> {
                    row += field.toString()
                    field.clear()
                }

                !quoted && (c == '\n' || c == '\r') -> {
                    if (c == '\r' && body.getOrNull(i + 1) == '\n') i++
                    row += field.toString()
                    field.clear()
                    rows += row
                    row = mutableListOf()
                }

                else -> {
                    field.append(c)
                }
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) {
            row += field.toString()
            rows += row
        }
        return rows.filter { r -> r.any { it.isNotEmpty() } }
    }
}
