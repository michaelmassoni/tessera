package io.github.michaelmassoni.tessera.health.engine.strength

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime

class HevyImportTest {
    private val zone = ZoneId.of("Europe/London")

    /** The bundled library, as the app reads it (unit tests run in the module's folder). */
    private val library = Library(Library.parse(File("src/main/assets/exercises.json").readText()))

    private val header =
        "\"title\",\"start_time\",\"end_time\",\"description\",\"exercise_title\",\"superset_id\",\"exercise_notes\"," +
            "\"set_index\",\"set_type\",\"weight_kg\",\"reps\",\"distance_km\",\"duration_seconds\",\"rpe\""

    private val sample =
        """
        $header
        "Push day","15 Dec 2026, 12:59","15 Dec 2026, 14:13","Good, ""strong"" day","Bench Press (Barbell)",,"Arch, then press",0,"warmup",20,10,,,
        "Push day","15 Dec 2026, 12:59","15 Dec 2026, 14:13","Good, ""strong"" day","Bench Press (Barbell)",,"",1,"normal",60,8,,,
        "Push day","15 Dec 2026, 12:59","15 Dec 2026, 14:13","Good, ""strong"" day","Chest Fly (Band)",,"",0,"dropset",,15,,,
        "Push day","15 Dec 2026, 12:59","15 Dec 2026, 14:13","Good, ""strong"" day","Plank",,"",0,"normal",,,,60,
        "Pull day","10 Dec 2026, 12:42","10 Dec 2026, 13:40","","Pull Up (Assisted)",,"",0,"failure",30,10,,,
        """.trimIndent()

    @Test
    fun everyHevyNameIsInTheLibrary() {
        val missing = HevyImport.NAMES.values.filter { library[it] == null }
        assertEquals(emptyList<String>(), missing)
    }

    @Test
    fun readsWorkoutsSetsAndNotes() {
        val result = HevyImport.parse(sample, library, emptyList(), zone)
        assertEquals(listOf("Push day", "Pull day"), result.sessions.map { it.title })
        val push = result.sessions[0]
        assertEquals(ZonedDateTime.of(2026, 12, 15, 12, 59, 0, 0, zone).toInstant().toEpochMilli(), push.start)
        assertEquals(74 * 60_000L, push.end - push.start)
        assertEquals("Good, \"strong\" day", push.note)

        val bench = push.exercises[0]
        assertEquals("Barbell_Bench_Press_-_Medium_Grip", bench.exerciseId)
        assertEquals("Arch, then press", bench.workoutNote)
        assertEquals(listOf(SetType.Warmup, SetType.Normal), bench.sets.map { it.type })
        assertEquals(60.0, bench.sets[1].kg!!, 0.0)
        assertTrue(bench.sets.all { it.done })
        // Library exercises keep Hevy's names.
        assertEquals("Bench Press (Barbell)", result.names["Barbell_Bench_Press_-_Medium_Grip"])

        // An unknown title becomes the user's own, its kind from the columns it uses.
        val fly = result.exercises.single()
        assertEquals("Chest Fly (Band)", fly.name)
        assertEquals(ExerciseKind.Reps, fly.kind)
        assertEquals("bands", fly.equipment)
        assertEquals(fly.id, push.exercises[1].exerciseId)
        assertEquals(SetType.Drop, push.exercises[1].sets[0].type)
        assertEquals(60, push.exercises[2].sets[0].seconds)

        val pull = result.sessions[1].exercises[0]
        assertEquals(ExerciseKind.Assisted, library.of(pull.exerciseId).kind)
        assertEquals(SetType.Failure, pull.sets[0].type)
    }

    @Test
    fun importingTwiceAddsNothing() {
        val first = HevyImport.parse(sample, library, emptyList(), zone)
        val again = HevyImport.parse(sample, library, first.sessions, zone)
        assertEquals(0, again.sessions.size)
        assertEquals(2, again.skipped)
    }

    @Test
    fun poundsAndMilesAreConverted() {
        val csv =
            """
            "title","start_time","end_time","exercise_title","set_type","weight_lbs","reps","distance_miles","duration_seconds"
            "Legs","1 Dec 2026, 09:00","1 Dec 2026, 10:00","Squat (Barbell)","normal",135,5,,
            "Legs","1 Dec 2026, 09:00","1 Dec 2026, 10:00","Running","normal",,,1,600
            """.trimIndent()
        val session = HevyImport.parse(csv, library, emptyList(), zone).sessions.single()
        assertEquals(61.235, session.exercises[0].sets[0].kg!!, 0.001)
        assertEquals(1.609, session.exercises[1].sets[0].km!!, 0.001)
    }

    @Test
    fun csvHandlesQuotesAndLineBreaks() {
        val rows = Csv.parse("a,\"b, c\",\"say \"\"hi\"\"\"\r\n\"two\nlines\",,x\n")
        assertEquals(listOf(listOf("a", "b, c", "say \"hi\""), listOf("two\nlines", "", "x")), rows)
    }

    /** The maintainer's own export, kept out of git: run where it's present (docs/health.md, Tests). */
    @Test
    fun maintainersExport() {
        val file = File("../../workout_data.csv")
        assumeTrue(file.exists())
        val result = HevyImport.parse(file.readText(), library, emptyList(), zone)
        assertEquals(18, result.sessions.size)
        val all = Library(library.all, result.exercises, result.names)
        val names = result.sessions.flatMap { s -> s.exercises.map { all.of(it.exerciseId).name } }.toSet()
        assertEquals(27, names.size)
        assertEquals(2, result.exercises.size)
        assertNotNull(names.find { it == "Pull Up (Assisted)" })
        // Previous for the newest pull day's first exercise is 30 kg × 10.
        val previous = Previous.sets(result.sessions, "Band_Assisted_Pull-Up")
        assertEquals(30.0, previous[0].kg!!, 0.0)
        assertEquals(10, previous[0].reps)
        // Supersets come through, as pairs (Hevy numbers them per workout).
        val grouped =
            result.sessions.flatMap { s ->
                s.exercises
                    .mapNotNull { it.superset }
                    .groupingBy { it }
                    .eachCount()
                    .values
            }
        assertTrue(grouped.isNotEmpty() && grouped.all { it >= 2 })
    }
}
