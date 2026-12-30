package io.github.michaelmassoni.tessera.health.data

import android.app.Application
import io.github.michaelmassoni.tessera.health.engine.Course
import io.github.michaelmassoni.tessera.health.engine.DoseForm
import io.github.michaelmassoni.tessera.health.engine.DoseTime
import io.github.michaelmassoni.tessera.health.engine.DoseUnit
import io.github.michaelmassoni.tessera.health.engine.HealthData
import io.github.michaelmassoni.tessera.health.engine.Medication
import io.github.michaelmassoni.tessera.health.engine.PlanFrom
import io.github.michaelmassoni.tessera.health.engine.Repeat
import io.github.michaelmassoni.tessera.health.engine.strength.ActiveSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** What [HealthStore] and [StrengthStore] do with files they can't use. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class HealthStoresTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val health = File(app.filesDir, "health.json")
    private val strength = File(app.filesDir, "strength.json")
    private val active = File(app.filesDir, "strength-active.json")

    private fun aside(file: File) =
        app.filesDir
            .listFiles()!!
            .single { it.name.startsWith(file.name + ".unreadable-") }
            .readText()

    private fun await(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < end && !condition()) Thread.sleep(5)
        assertTrue(condition())
    }

    @Test fun `an unreadable file is set aside, not written over`() {
        health.writeText("""{"version":1,"data":{"hab""")
        val store = HealthStore(app)
        assertTrue(store.update { it.copy(prefs = it.prefs) })
        assertEquals(HealthData(), HealthStore(app).current())
        assertEquals("""{"version":1,"data":{"hab""", aside(health))
    }

    @Test fun `a file from a newer version isn't touched`() {
        val newer = """{"version":2,"data":{"habits":7}}"""
        health.writeText(newer)
        assertFalse(HealthStore(app).update { it })
        assertEquals(newer, health.readText())
        assertFalse(app.filesDir.list()!!.any { "unreadable" in it })
    }

    @Test fun `medications are kept, and an unreadable or newer file is never written over`() {
        val file = File(app.filesDir, "medications.json")
        assertTrue(MedicationStore(app).update { it.save(MEDICATION) })
        assertEquals(listOf(MEDICATION), MedicationStore(app).current().medications)
        file.writeText("{cut")
        assertTrue(MedicationStore(app).update { it })
        assertEquals("{cut", aside(file))
        val newer = """{"version":3,"data":7}"""
        file.writeText(newer)
        assertFalse(MedicationStore(app).update { it })
        assertEquals(newer, file.readText())
    }

    @Test fun `medications saved before amounts had units are upgraded`() {
        val file = File(app.filesDir, "medications.json")
        file.writeText(
            """{"version":1,"data":{"medications":[{"id":"a","name":"Creatine","form":"Gram",""" +
                """"plans":[{"from":1,"repeat":{"type":"daily"},""" +
                """"times":[{"id":"t","minutes":1200,"amount":5.0,"anyTime":true}]}],"courses":[{"start":1}],"created":1}],"logs":[]}}""",
        )
        assertTrue(MedicationStore(app).update { it })
        val creatine = MedicationStore(app).current().medications.single()
        assertEquals(DoseForm.Powder, creatine.form)
        assertEquals(DoseTime("t", 1200, 5.0, anyTime = true, unit = DoseUnit.Gram), creatine.plan.times.single())
    }

    @Test fun `unreadable workouts are set aside, not written over`() {
        strength.writeText("""{"version":1,"da""")
        active.writeText("{cut")
        val store = StrengthStore(app)
        store.update { it.copy(names = mapOf("bench" to "Bench"), active = ActiveSession("s", "Push", 1)) }
        await { strength.exists() && active.exists() }
        assertEquals("""{"version":1,"da""", aside(strength))
        assertEquals("{cut", aside(active))
        await { StrengthStore(app).current().active?.title == "Push" }
        assertEquals("Bench", StrengthStore(app).current().names["bench"])
    }

    @Test fun `workouts from a newer version aren't touched`() {
        val newer = """{"version":2,"data":{"routines":7}}"""
        strength.writeText(newer)
        val store = StrengthStore(app)
        store.update { it.copy(names = mapOf("bench" to "Bench")) }
        store.update { it.copy(active = ActiveSession("s", "Push", 1)) }
        Thread.sleep(200)
        assertEquals(newer, strength.readText())
        assertFalse(app.filesDir.list()!!.any { "unreadable" in it })
    }

    private companion object {
        val MEDICATION =
            Medication(
                id = "mag",
                name = "Magnesium",
                plans = listOf(PlanFrom(20_000, Repeat.Daily, listOf(DoseTime("am", 480)))),
                courses = listOf(Course(20_000)),
                created = 20_000,
            )
    }
}
