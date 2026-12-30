package io.github.michaelmassoni.tessera.health.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.core.design.TesseraTextField
import io.github.michaelmassoni.tessera.health.R
import io.github.michaelmassoni.tessera.health.data.Entry
import io.github.michaelmassoni.tessera.health.engine.CustomEntry
import io.github.michaelmassoni.tessera.health.engine.CustomType
import io.github.michaelmassoni.tessera.health.engine.Kind
import io.github.michaelmassoni.tessera.health.engine.Metric
import io.github.michaelmassoni.tessera.health.engine.WorkoutType
import java.text.DecimalFormatSymbols
import java.text.NumberFormat
import java.text.ParsePosition
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.UUID

internal val numberKeyboard = KeyboardOptions(keyboardType = KeyboardType.Number)
internal val decimalKeyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal)

/**
 * A number typed in this locale ("72,4" or "72.4"); null if it isn't one. Thousands are read as such where the
 * locale writes them that way: "5,000" is five thousand in English, not five.
 */
fun parseNumber(text: String): Double? {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return null
    val group = DecimalFormatSymbols.getInstance().groupingSeparator
    if (Regex("[1-9][0-9]{0,2}(" + Regex.escape(group.toString()) + "[0-9]{3})+").matches(trimmed)) {
        return trimmed.filter { it != group }.toDouble()
    }
    trimmed.replace(',', '.').toDoubleOrNull()?.let { return it }
    val pos = ParsePosition(0)
    val n = NumberFormat.getNumberInstance().parse(trimmed, pos) ?: return null
    return if (pos.index == trimmed.length) n.toDouble() else null
}

/**
 * Adds or edits a record: a value (two for blood pressure) and when it was measured; for sleep,
 * when it started and ended; for a measurement on a scale, 1 to 5.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EntrySheet(
    target: EntryTarget,
    state: HealthState,
    onSave: (Entry) -> Unit,
    onSaveCustom: (CustomEntry) -> Unit,
    onDelete: (Metric, String) -> Unit,
    onDeleteCustom: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        EntryForm(target, state, onSave, onSaveCustom, onDelete, onDeleteCustom)
    }
}

@Composable
internal fun EntryForm(
    target: EntryTarget,
    state: HealthState,
    onSave: (Entry) -> Unit,
    onSaveCustom: (CustomEntry) -> Unit,
    onDelete: (Metric, String) -> Unit,
    onDeleteCustom: (String) -> Unit,
    modifier: Modifier = Modifier,
    now: Long = System.currentTimeMillis(),
) {
    val metric = metricOf(target.key)
    val type = state.data.customOf(target.key)
    val existing = target.existing
    val units = state.units
    val zone = ZoneId.systemDefault()

    fun initialText(v: Double?) =
        v
            ?.let {
                if (metric !=
                    null
                ) {
                    number(units.show(metric, it), units.decimals(metric)).replace(Regex("[\\s\\u00A0\\u202F]"), "")
                } else {
                    number(
                        it,
                        type?.decimals ?: 0,
                    )
                }
            }.orEmpty()
    var value by rememberSaveable { mutableStateOf(initialText(existing?.value)) }
    var second by rememberSaveable { mutableStateOf(existing?.second?.let { number(it, 0) }.orEmpty()) }
    var scale by rememberSaveable { mutableStateOf(existing?.value?.toInt() ?: 3) }
    // Sleep: last night, 23:00 to 07:00, unless editing.
    val defaultWake =
        Instant
            .ofEpochMilli(now)
            .atZone(zone)
            .toLocalDate()
            .atTime(7, 0)
            .atZone(zone)
            .toInstant()
            .toEpochMilli()
    var time by rememberSaveable {
        mutableLongStateOf(
            existing?.start ?: when (metric) {
                Metric.Sleep -> defaultWake - 8 * 3_600_000L
                Metric.Exercise -> now - 3_600_000L
                else -> now
            },
        )
    }
    var end by rememberSaveable { mutableLongStateOf(existing?.end ?: if (metric == Metric.Exercise) now else defaultWake) }
    var workout by rememberSaveable { mutableStateOf(existing?.workout ?: WorkoutType.Walk) }
    var tried by rememberSaveable { mutableStateOf(false) }

    val parsed = parseNumber(value)
    val parsedSecond = parseNumber(second)
    val valid =
        when {
            metric?.kind == Kind.Duration -> {
                end > time
            }

            type?.scale == true -> {
                true
            }

            metric != null -> {
                parsed != null && units.plausible(metric, parsed) &&
                    (!metric.paired || (parsedSecond != null && units.plausible(metric, parsedSecond)))
            }

            else -> {
                parsed != null
            }
        }

    fun save() {
        tried = true
        if (!valid) return
        when {
            type != null -> {
                onSaveCustom(
                    CustomEntry(
                        id = existing?.clientId ?: UUID.randomUUID().toString(),
                        typeId = type.id,
                        time = time,
                        offset = zone.rules.getOffset(Instant.ofEpochMilli(time)).totalSeconds,
                        value = if (type.scale) scale.toDouble() else parsed!!,
                    ),
                )
            }

            metric == Metric.Sleep -> {
                onSave(Entry(metric, Instant.ofEpochMilli(time), Instant.ofEpochMilli(end), clientId = existing?.clientId))
            }

            metric == Metric.Exercise -> {
                onSave(
                    Entry(
                        metric,
                        Instant.ofEpochMilli(time),
                        Instant.ofEpochMilli(end),
                        clientId = existing?.clientId,
                        recordId = existing?.id,
                        workout = workout,
                    ),
                )
            }

            metric != null -> {
                onSave(
                    Entry(
                        metric = metric,
                        time = Instant.ofEpochMilli(time),
                        value = units.store(metric, parsed!!),
                        second = if (metric.paired) parsedSecond else null,
                        clientId = existing?.clientId,
                    ),
                )
            }
        }
    }

    val name =
        when {
            metric == Metric.Exercise -> stringResource(R.string.workout_other)
            metric != null -> metricName(metric)
            else -> type?.name.orEmpty()
        }
    Column(
        modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            name,
            style = MaterialTheme.typography.headlineSmall,
        )
        when {
            type?.scale == true -> {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    (1..5).forEach { n ->
                        SegmentedButton(
                            selected = scale == n,
                            onClick = { scale = n },
                            shape = SegmentedButtonDefaults.itemShape(n - 1, 5),
                        ) { Text(n.toString()) }
                    }
                }
            }

            metric == Metric.Sleep -> {
                DateTimeRow(stringResource(R.string.went_to_bed), time) { time = it }
                DateTimeRow(stringResource(R.string.woke_up), end) { end = it }
                if (tried && !valid) Text(stringResource(R.string.sleep_order), color = MaterialTheme.colorScheme.error)
            }

            metric == Metric.Exercise -> {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WorkoutType.entries.forEach { t ->
                        FilterChip(selected = workout == t, onClick = { workout = t }, label = { Text(workoutName(t)) })
                    }
                }
                DateTimeRow(stringResource(R.string.started), time) { time = it }
                DateTimeRow(stringResource(R.string.ended), end) { end = it }
                if (tried && !valid) Text(stringResource(R.string.workout_order), color = MaterialTheme.colorScheme.error)
            }

            else -> {
                val unit = metric?.let { unitLabel(it, units) } ?: type?.unit.orEmpty()
                val error = tried && !valid
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TesseraTextField(
                        value = value,
                        onValueChange = { value = it },
                        // Named with its unit ("Weight (kg)"), so it reads right before it's focused too.
                        label = {
                            Text(
                                when {
                                    metric?.paired == true -> stringResource(R.string.systolic)
                                    unit.isNotEmpty() -> stringResource(R.string.value_with_unit, name, unit)
                                    else -> name
                                },
                            )
                        },
                        singleLine = true,
                        isError = error,
                        keyboardOptions = decimalKeyboard,
                        modifier = Modifier.weight(1f),
                    )
                    if (metric?.paired == true) {
                        TesseraTextField(
                            value = second,
                            onValueChange = { second = it },
                            label = { Text(stringResource(R.string.diastolic)) },
                            suffix = { Text(unit) },
                            singleLine = true,
                            isError = error,
                            keyboardOptions = numberKeyboard,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                if (error) Text(stringResource(R.string.value_invalid), color = MaterialTheme.colorScheme.error)
            }
        }
        if (metric?.kind != Kind.Duration) DateTimeRow(stringResource(R.string.measured), time) { time = it }
        Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            val id = existing?.clientId
            if (id != null) {
                TextButton(onClick = {
                    if (type != null) {
                        onDeleteCustom(id)
                    } else if (metric != null) {
                        onDelete(metric, id)
                    }
                }) {
                    Text(stringResource(R.string.delete))
                }
            }
            Button(onClick = ::save) { Text(stringResource(R.string.save)) }
        }
    }
}

/** A date and a time, each opening its picker. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DateTimeRow(
    label: String,
    millis: Long,
    onChange: (Long) -> Unit,
) {
    val zone = ZoneId.systemDefault()
    val at = Instant.ofEpochMilli(millis).atZone(zone).toLocalDateTime()
    var pickingDate by rememberSaveable { mutableStateOf(false) }
    var pickingTime by rememberSaveable { mutableStateOf(false) }
    Column {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Named with the row's label, so a start and an end on the same day read apart.
            val date = at.toLocalDate().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
            val clock = at.toLocalTime().format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
            TextButton(
                onClick = { pickingDate = true },
                modifier = Modifier.semantics { contentDescription = "$label, $date" },
            ) { Text(date) }
            TextButton(
                onClick = { pickingTime = true },
                modifier = Modifier.semantics { contentDescription = "$label, $clock" },
            ) { Text(clock) }
        }
    }

    fun set(next: LocalDateTime) = onChange(next.atZone(zone).toInstant().toEpochMilli())
    if (pickingDate) {
        val picker =
            rememberDatePickerState(
                initialSelectedDateMillis =
                    at
                        .toLocalDate()
                        .atStartOfDay(ZoneOffset.UTC)
                        .toInstant()
                        .toEpochMilli(),
            )
        DatePickerDialog(
            onDismissRequest = { pickingDate = false },
            confirmButton = {
                TextButton(onClick = {
                    picker.selectedDateMillis?.let {
                        set(
                            Instant
                                .ofEpochMilli(it)
                                .atZone(ZoneOffset.UTC)
                                .toLocalDate()
                                .atTime(at.toLocalTime()),
                        )
                    }
                    pickingDate = false
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { pickingDate = false }) { Text(stringResource(R.string.cancel)) } },
        ) { DatePicker(picker) }
    }
    if (pickingTime) {
        val picker = rememberTimePickerState(initialHour = at.hour, initialMinute = at.minute)
        AlertDialog(
            onDismissRequest = { pickingTime = false },
            confirmButton = {
                TextButton(onClick = {
                    set(at.toLocalDate().atTime(LocalTime.of(picker.hour, picker.minute)))
                    pickingTime = false
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { pickingTime = false }) { Text(stringResource(R.string.cancel)) } },
            text = { TimePicker(picker) },
        )
    }
}

/** The measurements not in the Add menu: the other metrics, custom ones, and a new one. */
@Composable
internal fun AddMoreDialog(
    state: HealthState,
    onChoose: (String) -> Unit,
    onNewType: () -> Unit,
    onDismiss: () -> Unit,
) {
    // The rest: Log lists weight, blood pressure, sleep and workouts itself.
    val metrics = if (state.connect == ConnectState.Ready) Metric.enterable - LOG_METRICS else emptyList()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_other)) },
        text = {
            // Plain rows on the dialog's own surface, as the settings choice dialogs.
            Column(Modifier.verticalScroll(rememberScrollState())) {
                metrics.forEach { m -> DialogRow(metricName(m)) { onChoose(m.key) } }
                state.data.customTypes.forEach { t -> DialogRow(t.name) { onChoose(t.key) } }
                DialogRow(stringResource(R.string.new_measurement), onNewType)
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun DialogRow(
    text: String,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(MaterialTheme.shapes.large)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

/** A new custom measurement: its name, and a unit or a 1 to 5 scale. */
@Composable
internal fun CustomTypeDialog(
    onSave: (CustomType) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    var unit by rememberSaveable { mutableStateOf("") }
    var scale by rememberSaveable { mutableStateOf(false) }
    var decimals by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.new_measurement)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.new_measurement_text), style = MaterialTheme.typography.bodyMedium)
                TesseraTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.measurement_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                SwitchRow(stringResource(R.string.scale_1_to_5), scale) { scale = it }
                if (!scale) {
                    TesseraTextField(
                        value = unit,
                        onValueChange = { unit = it },
                        label = { Text(stringResource(R.string.unit_optional)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    SwitchRow(stringResource(R.string.with_decimals), decimals) { decimals = it }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(CustomType(UUID.randomUUID().toString(), name.trim(), unit.trim(), scale, if (decimals && !scale) 1 else 0))
                },
                enabled = name.isNotBlank(),
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun SwitchRow(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = checked, onValueChange = onChange, role = Role.Switch)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** The metrics Log offers by name; Other measurement lists the rest. */
internal val LOG_METRICS = listOf(Metric.Weight, Metric.BloodPressure, Metric.Sleep, Metric.Exercise)
