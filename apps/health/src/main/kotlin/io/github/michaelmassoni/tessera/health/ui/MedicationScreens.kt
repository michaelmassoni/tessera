package io.github.michaelmassoni.tessera.health.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.health.R
import io.github.michaelmassoni.tessera.health.engine.Course
import io.github.michaelmassoni.tessera.health.engine.Dose
import io.github.michaelmassoni.tessera.health.engine.DoseKey
import io.github.michaelmassoni.tessera.health.engine.DoseLog
import io.github.michaelmassoni.tessera.health.engine.DoseStatus
import io.github.michaelmassoni.tessera.health.engine.DoseUnit
import io.github.michaelmassoni.tessera.health.engine.Medication
import io.github.michaelmassoni.tessera.health.engine.Repeat
import io.github.michaelmassoni.tessera.health.engine.critical
import io.github.michaelmassoni.tessera.health.engine.lastTaken
import io.github.michaelmassoni.tessera.health.engine.supply
import io.github.michaelmassoni.tessera.health.reminders.CriticalProblem
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** Today's doses on the Today screen (docs/health.md, Medications). Shown once there's a medication. */
@Composable
internal fun MedicationsToday(
    state: HealthState,
    onAll: () -> Unit,
    onAnswer: (List<DoseKey>, DoseStatus?) -> Unit,
    onTake: (String) -> Unit,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(
                    state.medications.medications
                        .filter { it.current(state.today) }
                        .title(),
                ),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            TextButton(onClick = onAll) { Text(stringResource(R.string.see_all)) }
        }
        DoseList(state, onAnswer, onTake, onOpen)
    }
}

/** The doses to tick off now, under their times. */
@Composable
private fun DoseList(
    state: HealthState,
    onAnswer: (List<DoseKey>, DoseStatus?) -> Unit,
    onTake: (String) -> Unit,
    onOpen: (String) -> Unit,
) {
    val doses = state.medications.checklist(state.today.atTime(state.time))
    val needed = state.medications.medications.filter { m -> m.asNeeded && m.courses.any { state.today.toEpochDay() in it } }
    if (doses.isEmpty() && needed.isEmpty()) {
        Text(
            stringResource(R.string.no_doses_today),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
    doses.groupBy { Triple(it.date, it.time.anyTime, it.time.minutes.takeUnless { _ -> it.time.anyTime }) }.values.forEach { group ->
        val time = doseTime(group.first())
        val label = if (group.first().date == state.today) time else stringResource(R.string.yesterday_at, time)
        val left = group.filter { it.log == null }
        Row(
            Modifier.padding(horizontal = 16.dp).heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                label,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            // Not for one taken several times a day at any time: that would tick off all of them at once.
            if (left.size > 1 && left.distinctBy { it.medication.id }.size == left.size) {
                val all = stringResource(R.string.take_all_named, label)
                TextButton(
                    onClick = { onAnswer(left.map { it.key }, DoseStatus.Taken) },
                    modifier = Modifier.semantics { contentDescription = all },
                ) { Text(stringResource(R.string.take_all)) }
            }
        }
        group.forEach { DoseRow(it, label, whichOf(it, group), onAnswer, onOpen) }
    }
    if (needed.isNotEmpty()) {
        Text(
            stringResource(R.string.as_needed),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp).semantics { heading() },
        )
        needed.forEach { NeededRow(it, state, onAnswer, onTake, onOpen) }
    }
}

@Composable
private fun DoseRow(
    dose: Dose,
    time: String,
    which: String?,
    onAnswer: (List<DoseKey>, DoseStatus?) -> Unit,
    onOpen: (String) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val answer = answerText(dose)
    ListItem(
        checked = dose.taken,
        onCheckedChange = { onAnswer(listOf(dose.key), if (it) DoseStatus.Taken else null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent, selectedContainerColor = Color.Transparent),
        leadingContent = {
            Icon(
                painterResource(
                    when {
                        dose.taken -> DesignR.drawable.ic_check_circle
                        dose.skipped -> DesignR.drawable.ic_block
                        else -> DesignR.drawable.ic_radio_button_unchecked
                    },
                ),
                null,
                tint = if (dose.taken) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        supportingContent = {
            val what = listOfNotNull(which, doseText(LocalResources.current, dose)).joinToString(" · ")
            Text(if (dose.log == null) what else "$answer · $what")
        },
        trailingContent = {
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(
                        painterResource(DesignR.drawable.ic_more_vert),
                        stringResource(R.string.dose_options, dose.medication.name, listOfNotNull(time, which).joinToString()),
                    )
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(if (dose.skipped) R.string.dose_unskip else R.string.dose_skip)) },
                        onClick = {
                            menu = false
                            onAnswer(listOf(dose.key), if (dose.skipped) null else DoseStatus.Skipped)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.history)) },
                        onClick = {
                            menu = false
                            onOpen(dose.medication.id)
                        },
                    )
                }
            }
        },
        modifier = Modifier.semantics { stateDescription = answer },
    ) { Text(dose.medication.name) }
}

/** An as-needed medication: when it was last taken, and a button for taking it now. */
@Composable
private fun NeededRow(
    medication: Medication,
    state: HealthState,
    onAnswer: (List<DoseKey>, DoseStatus?) -> Unit,
    onTake: (String) -> Unit,
    onOpen: (String) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val last = state.medications.lastTaken(medication)
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { Icon(painterResource(R.drawable.ic_pill), null) },
        supportingContent = {
            Column {
                Text(neededText(LocalResources.current, medication))
                Text(lastText(last, state.today))
            }
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val named = stringResource(R.string.take_named, medication.name)
                FilledTonalButton(onClick = { onTake(medication.id) }, modifier = Modifier.semantics { contentDescription = named }) {
                    Text(stringResource(R.string.take))
                }
                Box {
                    IconButton(onClick = { menu = true }) {
                        Icon(
                            painterResource(DesignR.drawable.ic_more_vert),
                            stringResource(R.string.dose_options, medication.name, stringResource(R.string.as_needed)),
                        )
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if (last != null && last.asNeeded && last.day == state.today.toEpochDay()) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.take_back)) },
                                onClick = {
                                    menu = false
                                    onAnswer(listOf(DoseKey(medication.id, last.day, last.timeId)), null)
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.history)) },
                            onClick = {
                                menu = false
                                onOpen(medication.id)
                            },
                        )
                    }
                }
            }
        },
    ) { Text(medication.name) }
}

/** "Last taken 14:20", with the date when it wasn't today. */
@Composable
private fun lastText(
    last: DoseLog?,
    today: LocalDate,
): String {
    if (last == null) return stringResource(R.string.dose_not_taken)
    val time = timeText(last.time())
    if (last.day == today.toEpochDay()) return stringResource(R.string.last_taken, time)
    return stringResource(R.string.last_taken_on, dateText(LocalDate.ofEpochDay(last.day)), time)
}

/** "08:00", or "Any time". */
@Composable
private fun doseTime(dose: Dose): String = if (dose.time.anyTime) stringResource(R.string.any_time) else timeText(dose.time.time)

/** "1 of 2", when [doses] has several of the same medication for any time. */
@Composable
private fun whichOf(
    dose: Dose,
    doses: List<Dose>,
): String? {
    val same = doses.filter { it.time.anyTime && it.medication.id == dose.medication.id }
    if (!dose.time.anyTime || same.size < 2) return null
    return stringResource(R.string.dose_of, same.indexOf(dose) + 1, same.size)
}

/** "Taken at 08:05", "Skipped" or "Not taken yet". */
@Composable
private fun answerText(dose: Dose): String {
    val log = dose.log ?: return stringResource(R.string.dose_not_taken)
    return if (log.status == DoseStatus.Taken) {
        stringResource(R.string.dose_taken_at, timeText(log.time()))
    } else {
        stringResource(R.string.dose_skipped)
    }
}

private fun DoseLog.time(): LocalTime = Instant.ofEpochMilli(at).atOffset(ZoneOffset.ofTotalSeconds(offset)).toLocalTime()

/** Every medication, after today's doses. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MedicationsScreen(
    state: HealthState,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onNew: () -> Unit,
    onAnswer: (List<DoseKey>, DoseStatus?) -> Unit,
    onTake: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val (current, stopped) = state.medications.medications.partition { it.current(state.today) }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.medications_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(DesignR.drawable.ic_arrow_back), stringResource(R.string.back))
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onNew) {
                Icon(painterResource(DesignR.drawable.ic_add), stringResource(R.string.new_medication))
            }
        },
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 88.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (state.medications.medications.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.no_medications),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            } else {
                item {
                    ListHeading(stringResource(R.string.today))
                    DoseList(state, onAnswer, onTake, onOpen)
                }
            }
            if (current.isNotEmpty()) {
                item {
                    HorizontalDivider(Modifier.padding(top = 8.dp))
                    ListHeading(stringResource(current.title()))
                }
                items(current, key = { it.id }) { MedicationRow(it, state, onOpen) }
            }
            if (stopped.isNotEmpty()) {
                item {
                    HorizontalDivider(Modifier.padding(top = 8.dp))
                    ListHeading(stringResource(R.string.stopped))
                }
                items(stopped, key = { it.id }) { MedicationRow(it, state, onOpen) }
            }
        }
    }
}

@Composable
private fun ListHeading(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(16.dp).semantics { heading() })
}

@Composable
private fun MedicationRow(
    medication: Medication,
    state: HealthState,
    onOpen: (String) -> Unit,
) {
    ListItem(
        onClick = { onOpen(medication.id) },
        leadingContent = { Icon(painterResource(R.drawable.ic_pill), null) },
        supportingContent = {
            val course = medication.courses.lastOrNull()
            if (medication.current(state.today) || course == null) {
                val low = state.medications.supply(medication, state.today)?.takeIf { it.low(state.medications.lowDays) }
                Column {
                    Text(planText(medication))
                    if (low != null) {
                        val text = listOfNotNull(stringResource(R.string.running_low), coversText(LocalResources.current, low))
                        Text(text.joinToString(" · "), color = MaterialTheme.colorScheme.error)
                    }
                }
            } else {
                Text(courseText(course, state.today))
            }
        },
    ) { Text(listOf(medication.name, medication.strength).filter { it.isNotBlank() }.joinToString(" · ")) }
}

/** "Every day · 08:00, 20:00". */
@Composable
private fun planText(medication: Medication): String {
    if (medication.asNeeded) return stringResource(R.string.as_needed)
    return listOfNotNull(
        repeatText(medication.plan.repeat),
        medication.plan.times
            .filterNot { it.anyTime }
            .joinToString(", ") { timeText(it.time) }
            .ifEmpty { null },
        medication.plan.times
            .count { it.anyTime }
            .takeIf { it > 0 }
            ?.let { pluralStringResource(R.plurals.any_time_a_day, it, it) },
    ).joinToString(" · ")
}

@Composable
private fun courseText(
    course: Course,
    today: LocalDate,
): String {
    val start = LocalDate.ofEpochDay(course.start)
    val end = course.end?.let(LocalDate::ofEpochDay)
    return when {
        end != null -> stringResource(R.string.course_range, dateText(start), dateText(end))
        start.isAfter(today) -> stringResource(R.string.course_from, dateText(start))
        else -> stringResource(R.string.course_since, dateText(start))
    }
}

/** One medication: its calendar, how many doses were taken, and its courses. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MedicationScreen(
    medication: Medication,
    state: HealthState,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onAnswer: (List<DoseKey>, DoseStatus?) -> Unit,
    onTake: (LocalDateTime) -> Unit,
    onStock: (Double?, DoseUnit) -> Unit,
    onRefill: (Double) -> Unit,
    onStop: () -> Unit,
    onFixCritical: () -> Unit,
    onRestart: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var stopping by rememberSaveable { mutableStateOf(false) }
    var day by rememberSaveable { mutableStateOf<Long?>(null) }
    val current = medication.current(state.today)
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(medication.name) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(DesignR.drawable.ic_arrow_back), stringResource(R.string.back))
                    }
                },
                actions = {
                    IconButton(onClick = onEdit) {
                        Icon(painterResource(DesignR.drawable.ic_edit), stringResource(R.string.edit))
                    }
                    Box {
                        IconButton(onClick = { menu = true }) {
                            Icon(painterResource(DesignR.drawable.ic_more_vert), stringResource(R.string.more_options))
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(if (current) R.string.stop else R.string.start_again)) },
                                onClick = {
                                    menu = false
                                    if (current) stopping = true else onRestart()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.delete)) },
                                onClick = {
                                    menu = false
                                    deleting = true
                                },
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (current && medication.critical) state.critical?.let { CriticalCard(it, onFixCritical) }
            val resources = LocalResources.current
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val muted = MaterialTheme.colorScheme.onSurfaceVariant
                Text(
                    if (current) repeatText(medication.plan.repeat) else stringResource(R.string.stopped),
                    style = MaterialTheme.typography.bodyLarge,
                    color = muted,
                )
                if (current && medication.asNeeded) {
                    val last = state.medications.lastTaken(medication)
                    listOf(neededText(resources, medication), lastText(last, state.today)).forEach {
                        Text(it, style = MaterialTheme.typography.bodyLarge, color = muted)
                    }
                } else if (current) {
                    val any = medication.plan.times.count { it.anyTime }
                    medication.plan.times
                        .distinctBy { if (it.anyTime) "" else it.id }
                        .forEach { time ->
                            val dose = Dose(medication, state.today, time, null)
                            Text(
                                (if (time.anyTime) pluralStringResource(R.plurals.any_time_a_day, any, any) else timeText(time.time)) +
                                    " · " +
                                    doseText(resources, dose),
                                style = MaterialTheme.typography.bodyLarge,
                                color = muted,
                            )
                        }
                }
            }
            StockBlock(medication, state, onStock, onRefill)
            MedicationCalendar(medication, state.medications, state.today, onDay = { day = it.toEpochDay() })
            val (taken, total) = state.medications.adherence(medication, state.today)
            val needed = state.medications.takenAsNeeded(medication, state.today)
            InfoBlock(
                stringResource(R.string.last_30_days),
                listOfNotNull(
                    pluralStringResource(R.plurals.doses_taken_of, total, taken, total).takeIf { total > 0 },
                    pluralStringResource(R.plurals.doses_as_needed, needed, needed).takeIf { needed > 0 },
                    stringResource(R.string.no_doses_yet).takeIf { total == 0 && needed == 0 },
                ),
            )
            if (medication.courses.isNotEmpty()) {
                InfoBlock(stringResource(R.string.courses), medication.courses.reversed().map { courseText(it, state.today) })
            }
        }
    }
    day?.let { epochDay ->
        ModalBottomSheet(onDismissRequest = { day = null }) {
            DaySheet(medication, state, LocalDate.ofEpochDay(epochDay), onAnswer, onTake)
        }
    }
    if (stopping) {
        ConfirmDialog(
            title = stringResource(R.string.stop_medication_title, medication.name),
            text = stringResource(R.string.stop_medication_text),
            confirm = stringResource(R.string.stop),
            onConfirm = {
                stopping = false
                onStop()
            },
            onDismiss = { stopping = false },
        )
    }
    if (deleting) {
        ConfirmDialog(
            title = stringResource(R.string.delete_habit_title, medication.name),
            text = stringResource(R.string.delete_medication_text),
            confirm = stringResource(R.string.delete),
            onConfirm = {
                deleting = false
                onDelete()
            },
            onDismiss = { deleting = false },
        )
    }
}

@Composable
private fun InfoBlock(
    title: String,
    lines: List<String>,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
        lines.forEach { Text(it, style = MaterialTheme.typography.bodyLarge) }
    }
}

@Composable
private fun ConfirmDialog(
    title: String,
    text: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** A day's doses, to fill in or correct. */
@Composable
internal fun DaySheet(
    medication: Medication,
    state: HealthState,
    date: LocalDate,
    onAnswer: (List<DoseKey>, DoseStatus?) -> Unit,
    onTake: (LocalDateTime) -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() },
        )
        val resources = LocalResources.current
        val doses = state.medications.doses(medication, date)
        doses.filter { it.asNeeded }.forEach { NeededDose(it) { onAnswer(listOf(it.key), null) } }
        doses.filterNot { it.asNeeded }.forEach { dose ->
            val time = listOfNotNull(doseTime(dose), whichOf(dose, doses)).joinToString()
            Column {
                Text(
                    time + " · " + amountText(resources, dose.time.unit, dose.time.amount),
                    style = MaterialTheme.typography.bodyLarge,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DoseStatus.entries.forEach { status ->
                        val on = dose.log?.status == status
                        val text = stringResource(if (status == DoseStatus.Taken) R.string.dose_taken else R.string.dose_skipped)
                        val named = stringResource(R.string.dose_named, text, time)
                        FilterChip(
                            selected = on,
                            onClick = { onAnswer(listOf(dose.key), if (on) null else status) },
                            label = { Text(text) },
                            leadingIcon = if (on) ({ Icon(painterResource(DesignR.drawable.ic_check), null) }) else null,
                            modifier = Modifier.semantics { contentDescription = named },
                        )
                    }
                }
            }
        }
        val day = date.toEpochDay()
        if (medication.planOn(day).repeat == Repeat.AsNeeded && medication.courses.any { day in it }) {
            var adding by rememberSaveable { mutableStateOf(false) }
            TextButton(onClick = { adding = true }) { Text(stringResource(R.string.add_dose)) }
            if (adding) {
                TimeDialog(
                    if (date == state.today) state.time else LocalTime.NOON,
                    onPick = { onTake(date.atTime(it)) },
                    onDismiss = { adding = false },
                )
            }
        }
    }
}

/** A dose taken as needed, with a button to take it out again. */
@Composable
private fun NeededDose(
    dose: Dose,
    onRemove: () -> Unit,
) {
    val time = timeText(dose.time.time)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            time + " · " + amountText(LocalResources.current, dose.time.unit, dose.time.amount),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onRemove) {
            Icon(painterResource(DesignR.drawable.ic_close), stringResource(R.string.remove_dose, time))
        }
    }
}

/** Critical reminders can't do their job, and the setting that fixes it (docs/health.md, Medications, Reminders). */
@Composable
internal fun CriticalCard(
    problem: CriticalProblem,
    onFix: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(
                    when (problem) {
                        CriticalProblem.Notifications -> R.string.critical_off_title
                        CriticalProblem.Silenced -> R.string.critical_silenced_title
                        CriticalProblem.Late -> R.string.critical_late_title
                    },
                ),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(
                    when (problem) {
                        CriticalProblem.Notifications -> R.string.critical_off_text
                        CriticalProblem.Silenced -> R.string.critical_silenced_text
                        CriticalProblem.Late -> R.string.critical_late_text
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(
                onClick = onFix,
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                modifier = Modifier.align(Alignment.End),
            ) { Text(stringResource(R.string.open_settings)) }
        }
    }
}
