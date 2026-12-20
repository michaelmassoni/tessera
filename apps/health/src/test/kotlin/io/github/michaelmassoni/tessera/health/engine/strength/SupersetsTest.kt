package io.github.michaelmassoni.tessera.health.engine.strength

import io.github.michaelmassoni.tessera.health.engine.strength.Logging.current
import io.github.michaelmassoni.tessera.health.engine.strength.Logging.finish
import io.github.michaelmassoni.tessera.health.engine.strength.Logging.removeExercise
import io.github.michaelmassoni.tessera.health.engine.strength.Logging.tick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SupersetsTest {
    private fun entry(
        id: String,
        sets: Int,
        rest: Int = 60,
    ) = ExerciseEntry(id, List(sets) { WorkSet(kg = 10.0, reps = 10) }, restSeconds = rest)

    private val three = listOf(entry("bench", 2), entry("raise", 3), entry("pushdown", 2))

    @Test
    fun joinLeaveAndTidy() {
        val joined = Supersets.join(three, 1, 2)
        assertEquals(listOf(null, 1, 1), joined.map { it.superset })
        // Joining an exercise to one already in a superset adds it to that superset.
        val all = Supersets.join(joined, 0, 1)
        assertEquals(listOf(1, 1, 1), all.map { it.superset })
        assertEquals(listOf(1, null, 1), Supersets.leave(all, 1).map { it.superset })
        // A superset left with one exercise ends.
        assertEquals(listOf(null, null, null), Supersets.leave(joined, 2).map { it.superset })
        assertEquals(mapOf(1 to 1), Supersets.numbers(joined))
    }

    @Test
    fun setsGoInRounds() {
        val joined = Supersets.join(three, 0, 2)
        assertEquals(
            listOf(0 to 0, 2 to 0, 0 to 1, 2 to 1, 1 to 0, 1 to 1, 1 to 2),
            Supersets.order(joined),
        )
        // The longer exercise carries on alone once the other runs out of sets.
        val uneven = Supersets.join(three, 0, 1)
        assertEquals(listOf(0 to 0, 1 to 0, 0 to 1, 1 to 1, 1 to 2, 2 to 0, 2 to 1), Supersets.order(uneven))
    }

    @Test
    fun restComesAfterTheRound() {
        val session = ActiveSession("a", "W", 0, exercises = Supersets.join(three, 1, 2))
        // Bench (not in the superset) rests after each set.
        assertNotNull(session.tick(0, 0, null, ExerciseKind.Weight, 0)!!.restUntil)
        val benched = session.tick(0, 0, null, ExerciseKind.Weight, 0)!!.tick(0, 1, null, ExerciseKind.Weight, 0)!!.copy(restUntil = null)
        assertEquals(1 to 0, benched.current())
        val first = benched.tick(1, 0, null, ExerciseKind.Weight, 0)!!
        assertNull(first.restUntil)
        assertEquals(2 to 0, first.current())
        val round = first.tick(2, 0, null, ExerciseKind.Weight, 0)!!
        assertNotNull(round.restUntil)
        assertEquals(1 to 1, round.current())
    }

    @Test
    fun removingAndFinishingEndLoneSupersets() {
        val session = ActiveSession("a", "W", 0, exercises = Supersets.join(three, 1, 2))
        assertEquals(listOf(null, null), session.removeExercise(2).exercises.map { it.superset })
        // Only the raise was done: the pushdown is dropped, so its superset ends.
        val ticked = session.tick(1, 0, null, ExerciseKind.Weight, 0)!!
        assertEquals(listOf(null), ticked.finish(1).exercises.map { it.superset })
    }
}
