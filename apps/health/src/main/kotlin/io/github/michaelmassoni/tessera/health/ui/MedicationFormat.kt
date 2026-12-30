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
        DoseForm.Gram -> R.string.form_gram
        DoseForm.Scoop -> R.string.form_scoop
        DoseForm.Spray -> R.string.form_spray
        DoseForm.Patch -> R.string.form_patch
        DoseForm.Drop -> R.string.form_drop
        DoseForm.Millilitre -> R.string.form_ml
        DoseForm.Puff -> R.string.form_puff
        DoseForm.Sachet -> R.string.form_sachet
        DoseForm.Unit -> R.string.form_unit
        DoseForm.Dose -> R.string.form_dose
    }

@PluralsRes
private fun formAmount(form: DoseForm): Int =
    when (form) {
        DoseForm.Capsule -> R.plurals.amount_capsule
        DoseForm.Tablet -> R.plurals.amount_tablet
        DoseForm.Softgel -> R.plurals.amount_softgel
        DoseForm.Gummy -> R.plurals.amount_gummy
        DoseForm.Gram -> R.plurals.amount_gram
        DoseForm.Scoop -> R.plurals.amount_scoop
        DoseForm.Spray -> R.plurals.amount_spray
        DoseForm.Patch -> R.plurals.amount_patch
        DoseForm.Drop -> R.plurals.amount_drop
        DoseForm.Millilitre -> R.plurals.amount_ml
        DoseForm.Puff -> R.plurals.amount_puff
        DoseForm.Sachet -> R.plurals.amount_sachet
        DoseForm.Unit -> R.plurals.amount_unit
        DoseForm.Dose -> R.plurals.amount_dose
    }

/** An amount without needless decimals: "2", "0.5". */
fun plainAmount(amount: Double): String =
    NumberFormat
        .getNumberInstance()
        .apply { maximumFractionDigits = 2 }
        .format(amount)

/** "2 capsules". */
fun amountText(
    resources: Resources,
    form: DoseForm,
    amount: Double,
): String = resources.getQuantityString(formAmount(form), if (amount == 1.0) 1 else 2, plainAmount(amount))

/** "2 capsules · 400 mg · With food": what to take, for the list and a reminder. */
fun doseText(
    resources: Resources,
    dose: Dose,
): String =
    listOf(amountText(resources, dose.medication.form, dose.time.amount), dose.medication.strength, dose.medication.note)
        .filter { it.isNotBlank() }
        .joinToString(" · ")

@Composable
fun repeatText(repeat: Repeat): String {
    val locale = LocalConfiguration.current.locales[0]
    return when (repeat) {
        Repeat.Daily -> stringResource(R.string.schedule_daily)

        is Repeat.Weekdays -> repeat.days.sorted().joinToString(", ") { DayOfWeek.of(it).getDisplayName(TextStyle.SHORT, locale) }

        is Repeat.EveryDays -> pluralStringResource(R.plurals.every_days, repeat.every, repeat.every)

        // Not offered yet (docs/health.md, Medications).
        Repeat.AsNeeded -> ""
    }
}
