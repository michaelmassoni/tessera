package io.github.michaelmassoni.tessera.health.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class DoseUnitsTest {
    private fun old(form: String) =
        """
        {"medications":[{"id":"a","name":"A","form":"$form","strength":"x","plans":[{"from":1,"repeat":{"type":"daily"},
        "times":[{"id":"t","minutes":480,"amount":2.0}]}],"courses":[{"start":1}],"created":1}],
        "logs":[{"medicationId":"a","day":2,"timeId":"t","status":"Taken","at":1,"offset":0,"amount":2.0,"minutes":480},
        {"medicationId":"gone","day":2,"timeId":"t","status":"Taken","at":1,"offset":0,"amount":1.0,"minutes":480}],"repeatMinutes":15}
        """

    private fun upgraded(form: String): MedicationData =
        Json.decodeFromJsonElement(DoseUnitUpgrade.upgrade(Json.parseToJsonElement(old(form)).jsonObject))

    @Test fun `what 1_10 saved keeps what its amounts counted`() {
        val expected =
            mapOf(
                "Capsule" to (DoseForm.Capsule to DoseUnit.Capsule),
                "Tablet" to (DoseForm.Tablet to DoseUnit.Tablet),
                "Softgel" to (DoseForm.Softgel to DoseUnit.Softgel),
                "Gummy" to (DoseForm.Gummy to DoseUnit.Gummy),
                "Gram" to (DoseForm.Powder to DoseUnit.Gram),
                "Scoop" to (DoseForm.Powder to DoseUnit.Scoop),
                "Millilitre" to (DoseForm.Liquid to DoseUnit.Millilitre),
                "Drop" to (DoseForm.Drops to DoseUnit.Drop),
                "Sachet" to (DoseForm.Sachet to DoseUnit.Sachet),
                "Spray" to (DoseForm.Spray to DoseUnit.Spray),
                "Puff" to (DoseForm.Inhaler to DoseUnit.Puff),
                "Patch" to (DoseForm.Patch to DoseUnit.Patch),
                "Unit" to (DoseForm.Injection to DoseUnit.Unit),
                "Dose" to (DoseForm.Other to DoseUnit.Dose),
            )
        expected.forEach { (name, now) ->
            val data = upgraded(name)
            val medication = data.medications.single()
            assertEquals(
                name,
                now,
                medication.form to
                    medication.plan.times
                        .single()
                        .unit,
            )
            assertEquals(name, listOf(now.second, DoseUnit.Dose), data.logs.map { it.unit })
        }
    }

    @Test fun `the upgrade changes nothing else`() {
        val data = upgraded("Gram")
        assertEquals("x", data.medications.single().strength)
        assertEquals(
            2.0,
            data.medications
                .single()
                .plan.times
                .single()
                .amount,
            0.0,
        )
        assertEquals(15, data.repeatMinutes)
    }

    @Test fun `no form offers a unit twice`() {
        DoseForm.entries.forEach { assertEquals(it.name, it.units.distinct(), it.units) }
    }
}
