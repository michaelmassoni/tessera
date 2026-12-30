package io.github.michaelmassoni.tessera.health.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.core.design.TesseraTextField
import io.github.michaelmassoni.tessera.health.R
import io.github.michaelmassoni.tessera.health.engine.Course
import io.github.michaelmassoni.tessera.health.engine.DoseForm
import io.github.michaelmassoni.tessera.health.engine.DoseTime
import io.github.michaelmassoni.tessera.health.engine.Medication
import io.github.michaelmassoni.tessera.health.engine.MedicationData
import io.github.michaelmassoni.tessera.health.engine.MedicationKind
import io.github.michaelmassoni.tessera.health.engine.PlanFrom
import io.github.michaelmassoni.tessera.health.engine.ReminderLevel
import io.github.michaelmassoni.tessera.health.engine.Repeat
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.TextStyle
import io.github.michaelmassoni.tessera.core.design.R as DesignR

private enum class RepeatChoice(
    val label: Int,
) {
    Daily(R.string.schedule_daily),
    Weekdays(R.string.schedule_weekdays),
    EveryDays(R.string.repeat_every_days),
    AsNeeded(R.string.as_needed),
}

/** A dose time as typed: the amount stays text until it's saved. */
private data class TimeDraft(
    val id: String,
    val minutes: Int,
    val amount: String,
) {
    val value: Double? get() = amountOf(amount)
    val time: LocalTime get() = timeOf(minutes)
}

internal fun amountOf(text: String): Double? = parseNumber(text)?.takeIf { it > 0 }

private fun timeOf(minutes: Int): LocalTime = LocalTime.of(minutes / 60, minutes % 60)

private const val MAX_ANY_TIME = 12

/** Picking the time an any-time dose is reminded of, rather than a dose's. */
private const val ANY_TIME = "any"

private val TimesSaver =
    listSaver<List<TimeDraft>, String>(
        save = { list -> list.flatMap { listOf(it.id, it.minutes.toString(), it.amount) } },
        restore = { saved -> saved.chunked(3).map { (id, minutes, amount) -> TimeDraft(id, minutes.toInt(), amount) } },
    )

/** A new medication, or an existing one's name, days, doses, dates and reminder (docs/health.md, Medications). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MedicationEditScreen(
    medication: Medication?,
    state: HealthState,
    onBack: () -> Unit,
    onSave: (Medication, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val today = state.today
    val repeat = medication?.plan?.repeat
    val course = medication?.courses?.lastOrNull()
    // A new one starts as the kind added last.
    var kind by rememberSaveable {
        mutableStateOf(
            medication?.kind ?: state.medications.medications
                .lastOrNull()
                ?.kind ?: MedicationKind.Medication,
        )
    }
    var name by rememberSaveable { mutableStateOf(medication?.name.orEmpty()) }
    var strength by rememberSaveable { mutableStateOf(medication?.strength.orEmpty()) }
    var note by rememberSaveable { mutableStateOf(medication?.note.orEmpty()) }
    var form by rememberSaveable { mutableStateOf(medication?.form ?: DoseForm.Capsule) }
    var unit by rememberSaveable {
        mutableStateOf(
            medication
                ?.plan
                ?.times
                ?.firstOrNull()
                ?.unit ?: form.units.first(),
        )
    }
    var choice by rememberSaveable {
        mutableStateOf(
            when (repeat) {
                is Repeat.Weekdays -> RepeatChoice.Weekdays
                is Repeat.EveryDays -> RepeatChoice.EveryDays
                Repeat.AsNeeded -> RepeatChoice.AsNeeded
                else -> RepeatChoice.Daily
            },
        )
    }
    var days by rememberSaveable { mutableStateOf((repeat as? Repeat.Weekdays)?.days?.toList() ?: listOf(1, 2, 3, 4, 5)) }
    var every by rememberSaveable { mutableIntStateOf((repeat as? Repeat.EveryDays)?.every ?: 2) }
    val planned = medication?.plan?.times.orEmpty()
    val plannedAny = planned.filter { it.anyTime }
    var anyTime by rememberSaveable { mutableStateOf(plannedAny.isNotEmpty()) }
    var anyIds by rememberSaveable { mutableStateOf(plannedAny.map { it.id }.ifEmpty { listOf(MedicationData.newId()) }) }
    var anyBy by rememberSaveable { mutableIntStateOf(plannedAny.firstOrNull()?.minutes ?: (20 * 60)) }
    var times by rememberSaveable(stateSaver = TimesSaver) {
        mutableStateOf(
            planned.filterNot { it.anyTime }.map { TimeDraft(it.id, it.minutes, editableAmount(it.amount)) }.ifEmpty { null }
                ?: listOf(TimeDraft(MedicationData.newId(), 8 * 60, "1")),
        )
    }
    var amount by rememberSaveable { mutableStateOf(editableAmount(planned.firstOrNull()?.amount ?: 1.0)) }
    // Whether each time has an amount of its own.
    var varied by rememberSaveable { mutableStateOf(planned.map { it.amount }.distinct().size > 1) }
    val needed = choice == RepeatChoice.AsNeeded
    val differ = varied && !needed && !anyTime && times.size > 1
    var start by rememberSaveable { mutableStateOf(course?.start ?: today.toEpochDay()) }
    var end by rememberSaveable { mutableStateOf(course?.end) }
    var reminder by rememberSaveable { mutableStateOf(medication?.reminder ?: ReminderLevel.Normal) }
    var picking by rememberSaveable { mutableStateOf<String?>(null) }
    var pickingStart by rememberSaveable { mutableStateOf(false) }
    var pickingEnd by rememberSaveable { mutableStateOf(false) }
    var tried by rememberSaveable { mutableStateOf(false) }
    var filling by rememberSaveable { mutableStateOf(false) }

    val ordered = end.let { it == null || it >= start }
    val amounts = if (differ) times.all { it.value != null } else amountOf(amount) != null
    val valid = name.isNotBlank() && (choice != RepeatChoice.Weekdays || days.isNotEmpty()) && amounts && ordered

    fun repeat(): Repeat =
        when (choice) {
            RepeatChoice.Daily -> {
                Repeat.Daily
            }

            RepeatChoice.Weekdays -> {
                Repeat.Weekdays(days.toSet())
            }

            RepeatChoice.AsNeeded -> {
                Repeat.AsNeeded
            }

            RepeatChoice.EveryDays -> {
                val same = (repeat as? Repeat.EveryDays)?.takeIf { it.every == every && start == course?.start }
                // Counted from the first day, or from today when an older course changes to it.
                same
                    ?: Repeat.EveryDays(
                        every,
                        if (medication == null ||
                            start != course?.start
                        ) {
                            start
                        } else {
                            maxOf(start, today.toEpochDay())
                        },
                    )
            }
        }

    fun edited(): Medication {
        val doses =
            if (needed) {
                listOf(DoseTime(times.first().id, times.first().minutes, amountOf(amount) ?: 1.0, unit = unit))
            } else if (anyTime) {
                anyIds.map { DoseTime(it, anyBy, amountOf(amount) ?: 1.0, anyTime = true, unit = unit) }
            } else {
                times
                    .map { DoseTime(it.id, it.minutes, (if (differ) it.value else amountOf(amount)) ?: 1.0, unit = unit) }
                    .sortedBy { it.minutes }
            }
        val base =
            medication ?: Medication(
                id = MedicationData.newId(),
                name = "",
                plans = listOf(PlanFrom(start, repeat(), doses)),
                courses = listOf(Course(start, end)),
                created = today.toEpochDay(),
                createdMinutes = state.time.hour * 60 + state.time.minute,
            )
        val dated =
            if (medication != null && (start != course?.start || end != course.end)) {
                base.withCourse(LocalDate.ofEpochDay(start), end?.let(LocalDate::ofEpochDay))
            } else {
                base
            }
        val described =
            dated.copy(
                name = name.trim(),
                kind = kind,
                strength = strength.trim(),
                note = note.trim(),
                form = form,
                reminder = if (needed) ReminderLevel.Off else reminder,
            )
        return if (medication == null) described else described.withPlan(repeat(), doses, today)
    }

    // The doses between a first day in the past and now, when that's new.
    fun earlier(): Int {
        val new = medication == null || start < (course?.start ?: today.toEpochDay())
        if (!new || start >= today.toEpochDay()) return 0
        val saved = edited()
        return state.medications
            .save(saved)
            .unrecorded(saved)
            .size
    }

    val title =
        when (kind) {
            MedicationKind.Medication -> if (medication == null) R.string.new_kind_medication else R.string.edit_medication
            MedicationKind.Supplement -> if (medication == null) R.string.new_kind_supplement else R.string.edit_supplement
        }

    fun save() {
        tried = true
        if (!valid) return
        if (earlier() > 0) filling = true else onSave(edited(), false)
    }

    Scaffold(
        modifier = modifier.imePadding(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(DesignR.drawable.ic_close), stringResource(R.string.cancel))
                    }
                },
                actions = { Button(onClick = ::save, modifier = Modifier.padding(end = 8.dp)) { Text(stringResource(R.string.save)) } },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Segments(
                MedicationKind.entries,
                kind,
                label = { if (it == MedicationKind.Medication) R.string.kind_medication else R.string.kind_supplement },
                onSelect = {
                    kind = it
                    // Critical is for medications.
                    if (it == MedicationKind.Supplement && reminder == ReminderLevel.Critical) reminder = ReminderLevel.Normal
                },
            )
            TesseraTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.medication_name)) },
                singleLine = true,
                isError = tried && name.isBlank(),
                supportingText = if (tried && name.isBlank()) ({ Text(stringResource(R.string.medication_name_needed)) }) else null,
                modifier = Modifier.fillMaxWidth(),
            )
            Dropdown(
                label = stringResource(R.string.medication_form),
                options = DoseForm.entries,
                selected = form,
                text = { stringResource(formName(it)) },
                onSelect = {
                    form = it
                    if (unit !in it.units) unit = it.units.first()
                },
                modifier = Modifier.fillMaxWidth(),
            )
            val resources = LocalResources.current
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!differ) {
                    AmountField(
                        amount,
                        onChange = { amount = it },
                        R.string.amount_each_time,
                        showError = tried,
                        modifier = Modifier.weight(1f),
                    )
                }
                Dropdown(
                    label = stringResource(R.string.amount_unit),
                    options = form.units,
                    selected = unit,
                    text = { unitText(resources, it, if (differ) 2.0 else amountOf(amount) ?: 1.0) },
                    onSelect = { unit = it },
                    modifier = Modifier.weight(1f),
                )
            }
            // What's in each capsule; an amount in mg says it already.
            if (unit.piece || strength.isNotBlank()) {
                TesseraTextField(
                    value = strength,
                    onValueChange = { strength = it },
                    label = {
                        Text(
                            stringResource(
                                R.string.strength_of_each,
                                unitText(resources, if (unit.piece) unit else form.units.first(), 1.0),
                            ),
                        )
                    },
                    placeholder = { Text(stringResource(R.string.medication_strength_example)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Section(stringResource(R.string.dose_times))
            Dropdown(
                label = stringResource(R.string.how_often),
                options = RepeatChoice.entries,
                selected = choice,
                text = { stringResource(it.label) },
                onSelect = { choice = it },
                modifier = Modifier.fillMaxWidth(),
            )
            if (choice == RepeatChoice.Weekdays) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DayOfWeek.entries.forEach { d ->
                        FilterChip(
                            selected = d.value in days,
                            onClick = { days = if (d.value in days) days - d.value else days + d.value },
                            label = { Text(d.getDisplayName(TextStyle.SHORT, LocalConfiguration.current.locales[0])) },
                        )
                    }
                }
            }
            if (choice == RepeatChoice.EveryDays) {
                Stepper(stringResource(R.string.days_between), every, 2..90) { every = it }
            }

            if (needed) {
                Text(
                    stringResource(R.string.as_needed_text),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Segments(
                    listOf(false, true),
                    anyTime,
                    label = { if (it) R.string.any_time else R.string.set_times },
                    onSelect = { anyTime = it },
                )
                if (anyTime) {
                    Stepper(stringResource(R.string.times_a_day), anyIds.size, 1..MAX_ANY_TIME) { count ->
                        anyIds = if (count > anyIds.size) anyIds + MedicationData.newId() else anyIds.take(count)
                    }
                }
                if (!anyTime) {
                    times.forEach { draft ->
                        TimeRow(
                            draft = draft,
                            unit = unitText(resources, unit, draft.value ?: 1.0).takeIf { differ },
                            removable = times.size > 1,
                            showError = tried,
                            onTime = { picking = draft.id },
                            onAmount = { text -> times = times.map { if (it.id == draft.id) it.copy(amount = text) else it } },
                            onRemove = {
                                times = times.filterNot { it.id == draft.id }
                                times.singleOrNull()?.takeIf { varied }?.let { amount = it.amount }
                            },
                        )
                    }
                    TextButton(
                        onClick = {
                            // Twelve hours after the last, to start from.
                            val last = times.last()
                            times = times + TimeDraft(MedicationData.newId(), (last.minutes + 12 * 60) % (24 * 60), last.amount)
                        },
                    ) { Text(stringResource(R.string.add_time)) }
                    if (times.size > 1) {
                        Row(
                            Modifier.fillMaxWidth().toggleable(
                                value = varied,
                                role = Role.Switch,
                                onValueChange = { on ->
                                    varied = on
                                    if (on) times = times.map { it.copy(amount = amount) } else amount = times.first().amount
                                },
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(stringResource(R.string.amounts_differ), Modifier.weight(1f))
                            Switch(checked = varied, onCheckedChange = null)
                        }
                    }
                }
            }

            Section(stringResource(R.string.dates))
            DateRow(stringResource(R.string.first_day), dateText(LocalDate.ofEpochDay(start)), onClick = { pickingStart = true })
            DateRow(
                stringResource(R.string.last_day),
                end?.let { dateText(LocalDate.ofEpochDay(it)) } ?: stringResource(R.string.no_last_day),
                onClick = { pickingEnd = true },
                onClear = if (end != null) ({ end = null }) else null,
            )
            if (!ordered) {
                Text(
                    stringResource(R.string.last_day_order),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            if (!needed) {
                Section(stringResource(R.string.reminder))
                Column(Modifier.selectableGroup()) {
                    ReminderLevel.entries.filter { it != ReminderLevel.Critical || kind == MedicationKind.Medication }.forEach { level ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .selectable(selected = reminder == level, role = Role.RadioButton, onClick = { reminder = level })
                                .heightIn(min = 48.dp)
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            RadioButton(selected = reminder == level, onClick = null)
                            Column {
                                Text(
                                    stringResource(
                                        when (level) {
                                            ReminderLevel.Off -> R.string.remind_off
                                            ReminderLevel.Normal -> if (anyTime) R.string.remind_not_taken else R.string.remind_normal
                                            ReminderLevel.Critical -> R.string.remind_critical
                                        },
                                    ),
                                )
                                val text =
                                    when (level) {
                                        ReminderLevel.Off -> {
                                            null
                                        }

                                        ReminderLevel.Normal -> {
                                            stringResource(R.string.remind_doses_text)
                                        }

                                        ReminderLevel.Critical -> {
                                            state.medications.repeatMinutes.let {
                                                pluralStringResource(
                                                    R.plurals.remind_critical_text,
                                                    it,
                                                    it,
                                                )
                                            }
                                        }
                                    }
                                if (text != null) {
                                    Text(
                                        text,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
                if (anyTime && reminder != ReminderLevel.Off) {
                    DateRow(stringResource(R.string.remind_by), timeText(timeOf(anyBy)), onClick = { picking = ANY_TIME })
                }
            }

            TesseraTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text(stringResource(R.string.medication_note)) },
                placeholder = { Text(stringResource(R.string.medication_note_example)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    picking?.let { id ->
        TimeDialog(
            timeOf(if (id == ANY_TIME) anyBy else times.firstOrNull { it.id == id }?.minutes ?: 0),
            onPick = { time ->
                val minutes = time.hour * 60 + time.minute
                if (id == ANY_TIME) anyBy = minutes
                times = times.map { if (it.id == id) it.copy(minutes = minutes) else it }
            },
            onDismiss = { picking = null },
        )
    }
    if (pickingStart) DayPicker(start, onPick = { start = it }, onDismiss = { pickingStart = false })
    if (pickingEnd) DayPicker(end ?: maxOf(start, today.toEpochDay()), onPick = { end = it }, onDismiss = { pickingEnd = false })
    if (filling) {
        val count = earlier()
        AlertDialog(
            onDismissRequest = { filling = false },
            title = { Text(stringResource(R.string.fill_title)) },
            text = { Text(pluralStringResource(R.plurals.fill_text, count, count)) },
            confirmButton = {
                TextButton(onClick = {
                    filling = false
                    onSave(edited(), true)
                }) { Text(stringResource(R.string.fill_yes)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    filling = false
                    onSave(edited(), false)
                }) { Text(stringResource(R.string.fill_no)) }
            },
        )
    }
}

/** A field that opens a list to choose from. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun <T> Dropdown(
    label: String,
    options: List<T>,
    selected: T,
    text: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }, modifier = modifier) {
        TesseraTextField(
            value = text(selected),
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = open) },
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(text(option)) },
                    onClick = {
                        onSelect(option)
                        open = false
                    },
                )
            }
        }
    }
}

/** One of a few choices, side by side. */
@Composable
private fun <T> Segments(
    options: List<T>,
    selected: T,
    label: (T) -> Int,
    onSelect: (T) -> Unit,
) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, option ->
            SegmentedButton(
                selected = option == selected,
                onClick = { onSelect(option) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
            ) { Text(stringResource(label(option))) }
        }
    }
}

@Composable
internal fun AmountField(
    amount: String,
    onChange: (String) -> Unit,
    label: Int,
    showError: Boolean,
    modifier: Modifier = Modifier,
    suffix: String? = null,
) {
    val wrong = showError && amountOf(amount) == null
    TesseraTextField(
        value = amount,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        singleLine = true,
        keyboardOptions = decimalKeyboard,
        suffix = suffix?.let { { Text(it) } },
        isError = wrong,
        supportingText = if (wrong) ({ Text(stringResource(R.string.amount_invalid)) }) else null,
        modifier = modifier,
    )
}

/** A dose's time, with its amount when it has a [unit] to show: when amounts differ. */
@Composable
private fun TimeRow(
    draft: TimeDraft,
    unit: String?,
    removable: Boolean,
    showError: Boolean,
    onTime: () -> Unit,
    onAmount: (String) -> Unit,
    onRemove: () -> Unit,
) {
    val time = timeText(draft.time)
    val change = stringResource(R.string.change_time_named, time)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick = onTime, modifier = Modifier.semantics { contentDescription = change }) { Text(time) }
        if (unit != null) {
            AmountField(draft.amount, onAmount, R.string.amount, showError, Modifier.weight(1f), suffix = unit)
        }
        if (removable) {
            IconButton(onClick = onRemove) {
                Icon(painterResource(DesignR.drawable.ic_close), stringResource(R.string.remove_time, time))
            }
        }
    }
}

@Composable
private fun DateRow(
    label: String,
    value: String,
    onClick: () -> Unit,
    onClear: (() -> Unit)? = null,
) {
    val named = "$label, $value"
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        OutlinedButton(onClick = onClick, modifier = Modifier.semantics { contentDescription = named }) { Text(value) }
        if (onClear != null) {
            IconButton(onClick = onClear) {
                Icon(painterResource(DesignR.drawable.ic_close), stringResource(R.string.clear_last_day))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayPicker(
    day: Long,
    onPick: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    // The picker works in UTC midnights.
    val picker =
        rememberDatePickerState(
            initialSelectedDateMillis =
                LocalDate
                    .ofEpochDay(day)
                    .atStartOfDay(ZoneOffset.UTC)
                    .toInstant()
                    .toEpochMilli(),
        )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                picker.selectedDateMillis?.let {
                    onPick(
                        Instant
                            .ofEpochMilli(it)
                            .atZone(ZoneOffset.UTC)
                            .toLocalDate()
                            .toEpochDay(),
                    )
                }
                onDismiss()
            }) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    ) { DatePicker(picker) }
}
