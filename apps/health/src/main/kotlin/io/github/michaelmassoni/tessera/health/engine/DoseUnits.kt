package io.github.michaelmassoni.tessera.health.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/** What an amount counts. A [piece] can have a strength of its own ("500 mg" in each capsule). */
@Serializable
enum class DoseUnit(
    val piece: Boolean = false,
) {
    Capsule(piece = true),
    Tablet(piece = true),
    Softgel(piece = true),
    Gummy(piece = true),
    Gram,
    Milligram,
    Microgram,
    InternationalUnit,
    Scoop(piece = true),
    Millilitre(piece = true),
    Drop(piece = true),
    Sachet(piece = true),
    Spray(piece = true),
    Puff(piece = true),
    Patch(piece = true),
    Unit,
    Dose(piece = true),
}

/** What it comes as, with the [units] its amounts can be in, the usual one first. */
@Serializable
enum class DoseForm(
    vararg units: DoseUnit,
) {
    Capsule(DoseUnit.Capsule, DoseUnit.Milligram, DoseUnit.Microgram, DoseUnit.Gram, DoseUnit.InternationalUnit),
    Tablet(DoseUnit.Tablet, DoseUnit.Milligram, DoseUnit.Microgram, DoseUnit.Gram, DoseUnit.InternationalUnit),
    Softgel(DoseUnit.Softgel, DoseUnit.Milligram, DoseUnit.Microgram, DoseUnit.Gram, DoseUnit.InternationalUnit),
    Gummy(DoseUnit.Gummy, DoseUnit.Milligram, DoseUnit.Microgram, DoseUnit.Gram, DoseUnit.InternationalUnit),
    Powder(DoseUnit.Gram, DoseUnit.Milligram, DoseUnit.Microgram, DoseUnit.Scoop),
    Liquid(DoseUnit.Millilitre, DoseUnit.Milligram, DoseUnit.Microgram, DoseUnit.Gram, DoseUnit.InternationalUnit),
    Drops(DoseUnit.Drop, DoseUnit.Millilitre, DoseUnit.Milligram, DoseUnit.Microgram, DoseUnit.InternationalUnit),
    Sachet(DoseUnit.Sachet, DoseUnit.Gram, DoseUnit.Milligram),
    Spray(DoseUnit.Spray, DoseUnit.Milligram, DoseUnit.Microgram, DoseUnit.InternationalUnit),
    Inhaler(DoseUnit.Puff, DoseUnit.Microgram, DoseUnit.Milligram),
    Patch(DoseUnit.Patch, DoseUnit.Milligram, DoseUnit.Microgram),
    Injection(DoseUnit.Unit, DoseUnit.Millilitre, DoseUnit.Milligram, DoseUnit.Microgram, DoseUnit.InternationalUnit),
    Other(DoseUnit.Dose, DoseUnit.Gram, DoseUnit.Milligram, DoseUnit.Microgram, DoseUnit.Millilitre, DoseUnit.InternationalUnit),
    ;

    val units: List<DoseUnit> = units.toList()
}

/**
 * Version 1 of `medications.json` (Health 1.9 and 1.10) kept no unit: the form said what amounts
 * counted. Gives each planned dose and each answer the unit it had, and forms their present names.
 */
object DoseUnitUpgrade {
    private val OLD =
        mapOf(
            "Gram" to (DoseForm.Powder to DoseUnit.Gram),
            "Scoop" to (DoseForm.Powder to DoseUnit.Scoop),
            "Millilitre" to (DoseForm.Liquid to DoseUnit.Millilitre),
            "Drop" to (DoseForm.Drops to DoseUnit.Drop),
            "Puff" to (DoseForm.Inhaler to DoseUnit.Puff),
            "Unit" to (DoseForm.Injection to DoseUnit.Unit),
            "Dose" to (DoseForm.Other to DoseUnit.Dose),
        )

    /** Upgrades the file's `data`. */
    fun upgrade(data: JsonObject): JsonObject {
        val units = mutableMapOf<String?, DoseUnit>()
        val medications =
            data.list("medications").map { medication ->
                val name = medication.text("form") ?: DoseForm.Capsule.name
                val (form, unit) = OLD[name] ?: DoseForm.valueOf(name).let { it to it.units.first() }
                units[medication.text("id")] = unit
                val plans =
                    medication.list("plans").map { plan ->
                        plan.with("times", JsonArray(plan.list("times").map { it.with("unit", JsonPrimitive(unit.name)) }))
                    }
                medication.with("form", JsonPrimitive(form.name)).with("plans", JsonArray(plans))
            }
        val logs = data.list("logs").map { it.with("unit", JsonPrimitive((units[it.text("medicationId")] ?: DoseUnit.Dose).name)) }
        return data.with("medications", JsonArray(medications)).with("logs", JsonArray(logs))
    }

    private fun JsonObject.list(key: String): List<JsonObject> = (this[key] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()

    private fun JsonObject.text(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull

    private fun JsonObject.with(
        key: String,
        value: JsonElement,
    ) = JsonObject(this + (key to value))
}
