package io.github.michaelmassoni.tessera.health.ui

import android.content.res.Resources
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.michaelmassoni.tessera.health.R
import io.github.michaelmassoni.tessera.health.engine.Dose
import io.github.michaelmassoni.tessera.health.engine.DoseForm
import io.github.michaelmassoni.tessera.health.engine.DoseUnit
import io.github.michaelmassoni.tessera.health.engine.Medication
import io.github.michaelmassoni.tessera.health.engine.MedicationKind
import io.github.michaelmassoni.tessera.health.engine.Repeat
import java.text.NumberFormat
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle

fun timeText(time: LocalTime): String = time.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))

fun dateText(date: LocalDate): String = date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

@StringRes
fun formName(form: DoseForm): Int =
    when (form) {
        DoseForm.Capsule -> R.string.form_capsule
        DoseForm.Tablet -> R.string.form_tablet
        DoseForm.Softgel -> R.string.form_softgel
        DoseForm.Gummy -> R.string.form_gummy
        DoseForm.Powder -> R.string.form_powder
        DoseForm.Liquid -> R.string.form_liquid
        DoseForm.Drops -> R.string.form_drops
        DoseForm.Sachet -> R.string.form_sachet
        DoseForm.Spray -> R.string.form_spray
        DoseForm.Inhaler -> R.string.form_inhaler
        DoseForm.Patch -> R.string.form_patch
        DoseForm.Injection -> R.string.form_injection
        DoseForm.Other -> R.string.form_other
    }

@PluralsRes
private fun unitPlural(unit: DoseUnit): Int =
    when (unit) {
        DoseUnit.Capsule -> R.plurals.unit_capsule
        DoseUnit.Dose -> R.plurals.unit_dose
        DoseUnit.Drop -> R.plurals.unit_drop
        DoseUnit.Gram -> R.plurals.unit_g
        DoseUnit.Gummy -> R.plurals.unit_gummy
        DoseUnit.InternationalUnit -> R.plurals.unit_iu
        DoseUnit.Microgram -> R.plurals.unit_mcg
        DoseUnit.Milligram -> R.plurals.unit_mg
        DoseUnit.Millilitre -> R.plurals.unit_ml
        DoseUnit.Patch -> R.plurals.unit_patch
        DoseUnit.Puff -> R.plurals.unit_puff
        DoseUnit.Sachet -> R.plurals.unit_sachet
        DoseUnit.Scoop -> R.plurals.unit_scoop
        DoseUnit.Softgel -> R.plurals.unit_softgel
        DoseUnit.Spray -> R.plurals.unit_spray
        DoseUnit.Tablet -> R.plurals.unit_tablet
        DoseUnit.Unit -> R.plurals.unit_unit
    }

/** "capsule" for one, "capsules" for any other [amount]. */
fun unitText(
    resources: Resources,
    unit: DoseUnit,
    amount: Double,
): String = resources.getQuantityText(unitPlural(unit), if (amount == 1.0) 1 else 2).toString()

/** An amount without needless decimals: "2", "0.5", "5,000". Some doses are as small as 0.0125 mg. */
fun plainAmount(amount: Double): String =
    NumberFormat
        .getNumberInstance()
        .apply { maximumFractionDigits = 4 }
        .format(amount)

/** The same to edit, exact and without separators for thousands: "5000". */
fun editableAmount(amount: Double): String =
    NumberFormat
        .getNumberInstance()
        .apply {
            isGroupingUsed = false
            maximumFractionDigits = 9
        }.format(amount)

/** "2 capsules". */
fun amountText(
    resources: Resources,
    unit: DoseUnit,
    amount: Double,
): String = resources.getString(R.string.amount_of, plainAmount(amount), unitText(resources, unit, amount))

/** "2 capsules · 400 mg · With food": what to take, for the list and a reminder. */
fun doseText(
    resources: Resources,
    dose: Dose,
): String =
    listOf(amountText(resources, dose.time.unit, dose.time.amount), dose.medication.strength, dose.medication.note)
        .filter { it.isNotBlank() }
        .joinToString(" · ")

@Composable
fun repeatText(repeat: Repeat): String {
    val locale = LocalConfiguration.current.locales[0]
    return when (repeat) {
        Repeat.Daily -> stringResource(R.string.schedule_daily)
        is Repeat.Weekdays -> repeat.days.sorted().joinToString(", ") { DayOfWeek.of(it).getDisplayName(TextStyle.SHORT, locale) }
        is Repeat.EveryDays -> pluralStringResource(R.plurals.every_days, repeat.every, repeat.every)
        Repeat.AsNeeded -> stringResource(R.string.as_needed)
    }
}

/** What to call these: "Supplements" or "Medications" when they're all one kind, otherwise both. */
@StringRes
internal fun List<Medication>.title(): Int =
    when {
        isEmpty() -> R.string.medications_title
        all { it.kind == MedicationKind.Supplement } -> R.string.supplements
        all { it.kind == MedicationKind.Medication } -> R.string.medications
        else -> R.string.medications_title
    }
