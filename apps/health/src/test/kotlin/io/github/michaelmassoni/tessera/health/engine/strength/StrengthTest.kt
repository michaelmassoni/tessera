package io.github.michaelmassoni.tessera.health.engine.strength

import io.github.michaelmassoni.tessera.health.engine.WeightUnit
import io.github.michaelmassoni.tessera.health.engine.strength.Logging.addSet
import io.github.michaelmassoni.tessera.health.engine.strength.Logging.adjustRest
import io.github.michaelmassoni.tessera.health.engine.strength.Logging.current
import io.github.michaelmassoni.tessera.health.engine.strength.Logging.finish
import io.github.michaelmassoni.tessera.health.engine.strength.Logging.setSet
import io.github.michaelmassoni.tessera.health.engine.strength.Logging.tick
import io.github.michaelmassoni.tessera.health.engine.strength.Logging.update
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StrengthTest {
    private val bench = Exercise("bench", "Bench Press", equipment = "barbell", kind = ExerciseKind.Weight)
    private val pullUp = Exercise("pull", "Pull Up", kind = ExerciseKind.Reps)
    private val library = Library(listOf(bench, pullUp))

    private fun set(
        kg: Double?,
        reps: Int?,
        type: SetType = SetType.Normal,
        done: Boolean = true,
    ) = WorkSet(type = type, kg = kg, reps = reps, done = done)

    private fun session(
        start: Long,
        vararg sets: WorkSet,
        id: String = "bench",
    ) = Session(id = "s$start", title = "Push", start = start, end = start + 1, exercises = listOf(ExerciseEntry(id, sets.toList())))

    @Test
    fun previousIsTheLastWorkoutWithTheExercise() {
        val history = listOf(session(3, set(10.0, 10), id = "pull"), session(2, set(60.0, 8)), session(1, set(50.0, 12)))
        assertEquals(listOf(set(60.0, 8)), Previous.sets(history, "bench"))
        assertEquals(emptyList<WorkSet>(), Previous.sets(history, "squat"))
    }

    @Test
    fun previousMatchesWarmupsWithWarmups() {
        val previous = listOf(set(20.0, 10, SetType.Warmup), set(60.0, 8), set(60.0, 7))
        val now = listOf(WorkSet(), WorkSet(type = SetType.Warmup), WorkSet(), WorkSet())
        assertEquals(listOf(set(60.0, 8), set(20.0, 10, SetType.Warmup), set(60.0, 7), null), Previous.match(previous, now))
    }

    @Test
    fun hintsFallBackToThePlanThenTheSetBefore() {
        val entry =
            ExerciseEntry(
                "bench",
                sets = listOf(WorkSet(), WorkSet(), WorkSet(kg = 70.0), WorkSet()),
                plan = listOf(WorkSet(), WorkSet(kg = 55.0, reps = 10)),
            )
        val hints = Previous.hints(listOf(set(50.0, 12)), entry)
        assertEquals(50.0, hints[0]!!.kg!!, 0.0)
        assertEquals(55.0, hints[1]!!.kg!!, 0.0)
        // The third copies the second's hint; the fourth copies the third's typed weight.
        assertEquals(55.0, hints[2]!!.kg!!, 0.0)
        assertEquals(70.0, hints[3]!!.kg!!, 0.0)
        assertEquals(10, hints[3]!!.reps)
    }

    @Test
    fun epleyFromOneToTwelveReps() {
        assertEquals(100.0, Records.oneRepMax(set(100.0, 1))!!, 1e-9)
        assertEquals(80.0 * (1 + 10 / 30.0), Records.oneRepMax(set(80.0, 10))!!, 1e-9)
        assertNull(Records.oneRepMax(set(80.0, 13)))
        assertNull(Records.oneRepMax(set(null, 5)))
    }

    @Test
    fun volumeLeavesOutWarmupsUntickedAndBodyweight() {
        assertEquals(600.0, Records.volume(set(60.0, 10), ExerciseKind.Weight), 0.0)
        assertEquals(0.0, Records.volume(set(60.0, 10, SetType.Warmup), ExerciseKind.Weight), 0.0)
        assertEquals(0.0, Records.volume(set(60.0, 10, done = false), ExerciseKind.Weight), 0.0)
        assertEquals(0.0, Records.volume(set(30.0, 10), ExerciseKind.Assisted), 0.0)
        assertEquals(200.0, Records.volume(set(20.0, 10), ExerciseKind.Weighted), 0.0)
    }

    @Test
    fun bestsCoverEveryTypeAndSkipWarmups() {
        val history = listOf(session(2, set(100.0, 2, SetType.Warmup), set(60.0, 10)), session(1, set(70.0, 3), set(50.0, 12)))
        val bests = Records.bests(history, "bench", ExerciseKind.Weight)
        assertEquals(70.0, bests[RecordType.HeaviestWeight]!!, 0.0)
        assertEquals(80.0, bests[RecordType.OneRepMax]!!, 1e-9)
        assertEquals(600.0, bests[RecordType.SetVolume]!!, 0.0)
        assertEquals(810.0, bests[RecordType.SessionVolume]!!, 0.0)
    }

    @Test
    fun aRecordNeedsAnEarlierBestAndCanBeBeatenTwice() {
        val kind = ExerciseKind.Weight
        // First workout: nothing pops up.
        assertTrue(Records.live(emptyMap(), listOf(set(60.0, 10), set(70.0, 10)), kind).flatten().isEmpty())

        val bests = mapOf(RecordType.HeaviestWeight to 60.0, RecordType.OneRepMax to 80.0, RecordType.SetVolume to 600.0)
        val live = Records.live(bests, listOf(set(62.5, 5), set(65.0, 5), set(65.0, 5), set(100.0, 1, SetType.Warmup)), kind)
        assertEquals(listOf(RecordType.HeaviestWeight), live[0].map { it.type })
        assertEquals(listOf(RecordType.HeaviestWeight), live[1].map { it.type })
        // Equal isn't better, and warm-ups never count.
        assertTrue(live[2].isEmpty())
        assertTrue(live[3].isEmpty())
    }

    @Test
    fun sessionRecordsAndPace() {
        val bests = mapOf(RecordType.SessionReps to 20.0, RecordType.MostReps to 12.0)
        val broken = Records.broken(bests, listOf(set(null, 10), set(null, 11)), ExerciseKind.Reps)
        assertEquals(listOf(Record(RecordType.SessionReps, 21.0)), broken)

        val run = WorkSet(km = 5.0, seconds = 1500, done = true)
        val pace = Records.live(mapOf(RecordType.BestPace to 320.0), listOf(run), ExerciseKind.Distance)[0]
        assertEquals(listOf(Record(RecordType.BestPace, 300.0)), pace)
    }

    @Test
    fun setRecordsAreTheHeaviestForEachRepCount() {
        val history = listOf(session(2, set(60.0, 8), set(65.0, 5)), session(1, set(62.5, 8)))
        assertEquals(listOf(5 to 65.0, 8 to 62.5), Records.setRecords(history, "bench"))
    }

    @Test
    fun tickingTakesTheHintAndStartsTheRest() {
        val entry = ExerciseEntry("bench", sets = listOf(WorkSet(), WorkSet(type = SetType.Drop), WorkSet()), restSeconds = 90)
        val active = ActiveSession("a", "Push", 0, exercises = listOf(entry))
        assertNull(active.tick(0, 0, null, ExerciseKind.Weight, 1000))

        val ticked = active.tick(0, 0, WorkSet(kg = 60.0, reps = 8), ExerciseKind.Weight, 1000)!!
        assertEquals(set(60.0, 8), ticked.exercises[0].sets[0])
        // The next set is a drop set: no rest.
        assertNull(ticked.restUntil)
        val second = ticked.tick(0, 1, WorkSet(kg = 40.0, reps = 8), ExerciseKind.Weight, 2000)!!
        assertEquals(92_000L, second.restUntil)
        assertEquals(77_000L, second.adjustRest(-15, 3000).restUntil)
        assertNull(second.adjustRest(-100, 3000).restUntil)
        // Ticking again unticks, keeping the values.
        assertFalse(
            second
                .tick(0, 0, null, ExerciseKind.Weight, 4000)!!
                .exercises[0]
                .sets[0]
                .done,
        )
    }

    @Test
    fun currentIsTheFirstUntickedSet() {
        val a =
            ActiveSession(
                "a",
                "Push",
                0,
                exercises =
                    listOf(
                        ExerciseEntry("bench", listOf(set(60.0, 8), set(60.0, 8))),
                        ExerciseEntry("pull", listOf(set(null, 10, done = false))),
                    ),
            )
        assertEquals(1 to 0, a.current())
        assertEquals(null, a.copy(exercises = a.exercises.take(1)).current())
        assertEquals(0 to 1, a.setSet(0, 1, set(60.0, 8, done = false)).current())
    }

    @Test
    fun addSetKeepsTheTypeButNotWarmups() {
        val active = ActiveSession("a", "Push", 0, exercises = listOf(ExerciseEntry("bench", listOf(WorkSet(type = SetType.Warmup)))))
        assertEquals(
            SetType.Normal,
            active
                .addSet(0)
                .exercises[0]
                .sets[1]
                .type,
        )
    }

    @Test
    fun finishKeepsTickedSetsOnly() {
        val active =
            ActiveSession(
                "a",
                "Push",
                0,
                exercises =
                    listOf(
                        ExerciseEntry("bench", listOf(set(60.0, 8), set(60.0, null, done = false)), workoutNote = "Felt good"),
                        ExerciseEntry("pull", listOf(WorkSet())),
                    ),
            )
        val done = active.finish(end = 3_600_000)
        assertEquals(1, done.exercises.size)
        assertEquals(listOf(set(60.0, 8)), done.exercises[0].sets)
        assertEquals("Felt good", done.exercises[0].workoutNote)
        assertEquals(480.0, Records.volume(done.exercises, library), 0.0)
    }

    @Test
    fun routineUpdatesWhenSetsChange() {
        val routine =
            Routine(
                "r",
                "Push",
                listOf(
                    ExerciseEntry("bench", listOf(set(50.0, 10), set(50.0, 10)), restSeconds = 120, note = "Arch"),
                    ExerciseEntry("row", listOf(set(40.0, 12)), restSeconds = 90),
                ),
            )
        val started = Logging.fromRoutine("a", routine, 0)
        assertFalse(Routines.changed(routine, started))
        // Bench: the first set logged heavier, a third set added; the row skipped, not removed.
        val logged =
            started
                .setSet(0, 0, set(55.0, 10).copy(done = true))
                .addSet(0)
                .setSet(0, 2, set(45.0, 12).copy(done = true))
        assertTrue(Routines.changed(routine, logged))
        val updated = Routines.updated(routine, logged)
        assertEquals(listOf("bench", "row"), updated.exercises.map { it.exerciseId })
        assertEquals(listOf(55.0, 50.0, 45.0), updated.exercises[0].sets.map { it.kg })
        assertEquals(40.0, updated.exercises[1].sets[0].kg!!, 0.0)
        assertEquals(120, updated.exercises[0].restSeconds)
        assertEquals("Arch", updated.exercises[0].note)
        assertTrue(updated.exercises.flatMap { it.sets }.none { it.done })
        // A rest changed in the workout counts as a change too.
        assertTrue(Routines.changed(routine, started.update(1) { it.copy(restSeconds = 60) }))
    }

    @Test
    fun poundsRoundTrip() {
        for (lb in listOf(45.0, 135.0, 137.5, 225.0)) {
            val kg = Weights.store(lb, WeightUnit.Pounds)
            assertEquals(Weights.number(lb), Weights.text(kg, WeightUnit.Pounds))
        }
        assertEquals("62.5", Weights.number(62.5))
        assertEquals("60", Weights.number(60.0))
        assertEquals("1.25", Weights.number(1.25))
    }

    @Test
    fun searchMatchesEveryWord() {
        assertEquals(listOf(bench), library.search("press ben"))
        assertEquals(listOf(pullUp), library.search("", muscle = null, equipment = "body only"))
        assertEquals("custom:my_lift", Library.customId("My lift!", emptySet()))
        assertEquals("custom:my_lift_2", Library.customId("My lift", setOf("custom:my_lift")))
    }
}
