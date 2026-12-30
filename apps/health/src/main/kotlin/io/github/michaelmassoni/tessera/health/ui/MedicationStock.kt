package io.github.michaelmassoni.tessera.health.ui

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.health.R
import io.github.michaelmassoni.tessera.health.engine.DoseUnit
import io.github.michaelmassoni.tessera.health.engine.Medication
import io.github.michaelmassoni.tessera.health.engine.Supply
import io.github.michaelmassoni.tessera.health.engine.stockUnits
import io.github.michaelmassoni.tessera.health.engine.supply
import java.time.LocalTime

private enum class StockDialog { Set, Refill }

/** What's left of a medication, and buttons to refill or change it; or one to start keeping track (docs/health.md, Stock). */
@Composable
internal fun StockBlock(
    medication: Medication,
    state: HealthState,
    onStock: (Double?, DoseUnit) -> Unit,
    onRefill: (Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    var dialog by rememberSaveable { mutableStateOf<StockDialog?>(null) }
    val resources = LocalResources.current
    val supply = state.medications.supply(medication, state.today)
    val unit =
        medication.plan.times
            .firstOrNull()
            ?.unit ?: medication.form.units.first()
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.stock), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
        if (supply == null) {
            Text(
                stringResource(R.string.stock_text),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FilledTonalButton(onClick = { dialog = StockDialog.Set }) { Text(stringResource(R.string.stock_track)) }
        } else {
            val low = medication.current(state.today) && supply.low(state.medications.lowDays)
            val color = if (low) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
            Text(leftText(resources, supply), style = MaterialTheme.typography.bodyLarge, color = color)
            if (supply.mismatched) {
                Text(
                    stringResource(R.string.stock_mismatched, unitText(resources, unit, 2.0)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            } else if (medication.current(state.today) && supply.left > 0) {
                coversText(resources, supply)?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = color) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { dialog = StockDialog.Refill }) { Text(stringResource(R.string.refill)) }
                TextButton(onClick = { dialog = StockDialog.Set }) { Text(stringResource(R.string.stock_change)) }
            }
        }
    }
    when (dialog) {
        StockDialog.Set -> {
            val units = unit.stockUnits(medication.form)
            AmountDialog(
                title = stringResource(R.string.stock_set_title),
                units = units,
                unit = supply?.unit?.takeIf { it in units } ?: unit,
                amount = supply?.takeUnless { it.mismatched }?.let { editableAmount(it.left) }.orEmpty(),
                onSave = onStock,
                onDismiss = { dialog = null },
                onStopTracking = if (supply != null) ({ onStock(null, unit) }) else null,
            )
        }

        StockDialog.Refill -> {
            supply?.let {
                AmountDialog(
                    title = stringResource(R.string.refill_title),
                    units = listOf(it.unit),
                    unit = it.unit,
                    amount = "",
                    onSave = { amount, _ -> onRefill(amount) },
                    onDismiss = { dialog = null },
                )
            }
        }

        null -> {}
    }
}

@Composable
internal fun AmountDialog(
    title: String,
    units: List<DoseUnit>,
    unit: DoseUnit,
    amount: String,
    onSave: (Double, DoseUnit) -> Unit,
    onDismiss: () -> Unit,
    onStopTracking: (() -> Unit)? = null,
) {
    var text by rememberSaveable { mutableStateOf(amount) }
    var chosen by rememberSaveable { mutableStateOf(unit) }
    var tried by rememberSaveable { mutableStateOf(false) }
    val resources = LocalResources.current
    val value = amountOf(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AmountField(
                    text,
                    onChange = { text = it },
                    R.string.amount,
                    showError = tried,
                    modifier = Modifier.fillMaxWidth(),
                    suffix = if (units.size == 1) unitText(resources, chosen, value ?: 2.0) else null,
                )
                if (units.size > 1) {
                    Dropdown(
                        label = stringResource(R.string.amount_unit),
                        options = units,
                        selected = chosen,
                        text = { unitText(resources, it, value ?: 2.0) },
                        onSelect = { chosen = it },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (onStopTracking != null) {
                    TextButton(onClick = {
                        onStopTracking()
                        onDismiss()
                    }) { Text(stringResource(R.string.stock_stop)) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                tried = true
                if (value != null) {
                    onSave(value, chosen)
                    onDismiss()
                }
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TimeDialog(
    from: LocalTime,
    onPick: (LocalTime) -> Unit,
    onDismiss: () -> Unit,
) {
    val picker = rememberTimePickerState(initialHour = from.hour, initialMinute = from.minute)
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                onPick(LocalTime.of(picker.hour, picker.minute))
                onDismiss()
            }) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        text = { TimePicker(picker) },
    )
}

/** "54 capsules left", or "None left". */
internal fun leftText(
    resources: Resources,
    supply: Supply,
): String =
    if (supply.left <= 0) {
        resources.getString(R.string.stock_none)
    } else {
        resources.getString(R.string.stock_left, amountText(resources, supply.unit, supply.left))
    }

/** "Enough for about 27 days", or doses for one taken as needed; null when it can't be told. */
internal fun coversText(
    resources: Resources,
    supply: Supply,
): String? {
    val days = supply.days
    val doses = supply.doses
    return when {
        supply.left <= 0 -> resources.getString(R.string.stock_none)
        days == 0 || doses == 0 -> resources.getString(R.string.stock_short)
        days != null -> resources.getQuantityString(R.plurals.stock_days, days, days)
        doses != null -> resources.getQuantityString(R.plurals.stock_doses, doses, doses)
        else -> null
    }
}

/** "2 tablets · 500 mg · With food": what's taken when it's needed. */
internal fun neededText(
    resources: Resources,
    medication: Medication,
): String {
    val dose = medication.plan.times.firstOrNull()
    return listOf(dose?.let { amountText(resources, it.unit, it.amount) }.orEmpty(), medication.strength, medication.note)
        .filter { it.isNotBlank() }
        .joinToString(" · ")
}
