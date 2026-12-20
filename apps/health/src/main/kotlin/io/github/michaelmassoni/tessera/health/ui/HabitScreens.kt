package io.github.michaelmassoni.tessera.health.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.core.design.TesseraTextField
import io.github.michaelmassoni.tessera.health.R
import io.github.michaelmassoni.tessera.health.engine.AutoGoal
import io.github.michaelmassoni.tessera.health.engine.Cell
import io.github.michaelmassoni.tessera.health.engine.Habit
import io.github.michaelmassoni.tessera.health.engine.HabitProgress
import io.github.michaelmassoni.tessera.health.engine.Metric
import io.github.michaelmassoni.tessera.health.engine.Schedule
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.UUID
import kotlin.math.roundToInt
import io.github.michaelmassoni.tessera.core.design.R as DesignR

private fun HealthState.progress(habit: Habit) = HabitProgress(habit, data.checkIns, habit.auto?.let { series(it.metric).days }.orEmpty())

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HabitsScreen(
    state: HealthState,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onNew: () -> Unit,
    onCheckIn: (String, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val (archived, active) = state.data.habits.partition { it.archived }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.habits)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(DesignR.drawable.ic_arrow_back), stringResource(R.string.back))
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onNew) {
                Icon(painterResource(DesignR.drawable.ic_add), stringResource(R.string.new_habit))
            }
        },
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 88.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (state.data.habits.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.no_habits),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            items(active, key = { it.id }) { HabitRow(it, state, onOpen, onCheckIn) }
            if (archived.isNotEmpty()) {
                item {
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    Text(
                        stringResource(R.string.archived),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(16.dp).semantics { heading() },
                    )
                }
                items(archived, key = { it.id }) { HabitRow(it, state, onOpen, null) }
            }
        }
    }
}

@Composable
private fun HabitRow(
    habit: Habit,
    state: HealthState,
    onOpen: (String) -> Unit,
    onCheckIn: ((String, Int) -> Unit)?,
) {
    val progress = state.progress(habit)
    val done = progress.done(state.today)
    val streak = progress.streak(state.today)
    ListItem(
        onClick = { onOpen(habit.id) },
        supportingContent = {
            Text(scheduleText(habit.schedule) + " · " + pluralStringResource(R.plurals.streak, streak, streak))
        },
        trailingContent =
            if (onCheckIn != null && (progress.scheduled(state.today) || done)) {
                {
                    IconToggleButton(
                        checked = done,
                        onCheckedChange = { onCheckIn(habit.id, if (it || habit.target > 1) 1 else -progress.count(state.today)) },
                    ) {
                        Icon(
                            painterResource(if (done) DesignR.drawable.ic_check_circle else DesignR.drawable.ic_radio_button_unchecked),
                            stringResource(if (done) R.string.mark_not_done_named else R.string.mark_done_named, habit.name),
                        )
                    }
                }
            } else {
                null
            },
    ) { Text(habit.name) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HabitScreen(
    habit: Habit,
    state: HealthState,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onCheckIn: (Int) -> Unit,
    onArchive: (Boolean) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val progress = state.progress(habit)
    val count = progress.count(state.today)
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(habit.name) },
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
                                text = { Text(stringResource(if (habit.archived) R.string.unarchive else R.string.archive)) },
                                onClick = {
                                    menu = false
                                    onArchive(!habit.archived)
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
            Text(
                scheduleText(habit.schedule),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.today), style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (progress.done(
                                    state.today,
                                )
                            ) {
                                stringResource(R.string.done_today)
                            } else {
                                stringResource(R.string.not_done_today)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    OutlinedIconButton(onClick = { onCheckIn(-1) }, enabled = count > 0) {
                        Icon(painterResource(R.drawable.ic_remove), stringResource(R.string.check_in_less))
                    }
                    Text(
                        if (habit.target > 1) "$count / ${habit.target}" else count.toString(),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                    FilledIconButton(onClick = { onCheckIn(1) }) {
                        Icon(painterResource(DesignR.drawable.ic_add), stringResource(R.string.check_in))
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val weekly = habit.schedule is Schedule.PerWeek
                val streak = progress.streak(state.today)
                val best = progress.best(state.today)
                StatCard(
                    stringResource(R.string.current_streak),
                    if (weekly) {
                        pluralStringResource(
                            R.plurals.weeks,
                            streak,
                            streak,
                        )
                    } else {
                        pluralStringResource(R.plurals.days, streak, streak)
                    },
                    Modifier.weight(1f),
                )
                StatCard(
                    stringResource(R.string.best_streak),
                    if (weekly) pluralStringResource(R.plurals.weeks, best, best) else pluralStringResource(R.plurals.days, best, best),
                    Modifier.weight(1f),
                )
                StatCard(
                    stringResource(R.string.last_30_days),
                    progress.completion(state.today)?.let { "${(it * 100).roundToInt()}%" } ?: "–",
                    Modifier.weight(1f),
                )
            }
            Text(stringResource(R.string.history), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
            HabitGrid(progress, state.today)
            habit.reminder?.let {
                val time = LocalTime.of(it / 60, it % 60).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
                Text(stringResource(R.string.reminder_at, time), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(stringResource(R.string.delete_habit_title, habit.name)) },
            text = { Text(stringResource(R.string.delete_habit_text)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = false
                    onDelete()
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun StatCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Card(modifier) {
        Column(Modifier.padding(12.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** 13 weeks of days, a column per week, Monday at the top. Decorative for TalkBack: the stats say the same. */
@Composable
private fun HabitGrid(
    progress: HabitProgress,
    today: LocalDate,
) {
    val done = MaterialTheme.colorScheme.primary
    val missed = MaterialTheme.colorScheme.surfaceContainerHighest
    val off = MaterialTheme.colorScheme.surfaceContainerLow
    Row(Modifier.clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        progress.grid(today).forEach { week ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                week.forEach { (_, cell) ->
                    val color =
                        when (cell) {
                            Cell.Done -> done
                            Cell.Missed -> missed
                            else -> off
                        }
                    Box(Modifier.size(16.dp).background(color, RoundedCornerShape(4.dp)))
                }
            }
        }
    }
}

private enum class ScheduleChoice { Daily, Weekdays, PerWeek }

private enum class AutoChoice { None, Steps, Sleep }

/** A new habit, or an existing one's name, schedule, target, reminder and automatic goal. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HabitEditScreen(
    habit: Habit?,
    today: LocalDate,
    onBack: () -> Unit,
    onSave: (Habit) -> Unit,
    modifier: Modifier = Modifier,
) {
    val current = habit?.schedule
    var name by rememberSaveable { mutableStateOf(habit?.name.orEmpty()) }
    var choice by rememberSaveable {
        mutableStateOf(
            when (current) {
                is Schedule.Weekdays -> ScheduleChoice.Weekdays
                is Schedule.PerWeek -> ScheduleChoice.PerWeek
                else -> ScheduleChoice.Daily
            },
        )
    }
    var days by rememberSaveable { mutableStateOf((current as? Schedule.Weekdays)?.days?.toList() ?: listOf(1, 2, 3, 4, 5)) }
    var times by rememberSaveable { mutableIntStateOf((current as? Schedule.PerWeek)?.times ?: 3) }
    var target by rememberSaveable { mutableIntStateOf(habit?.target ?: 1) }
    var reminder by rememberSaveable { mutableStateOf(habit?.reminder) }
    var pickingTime by rememberSaveable { mutableStateOf(false) }
    var auto by rememberSaveable {
        mutableStateOf(
            when (habit?.auto?.metric) {
                Metric.Steps -> AutoChoice.Steps
                Metric.Sleep -> AutoChoice.Sleep
                else -> AutoChoice.None
            },
        )
    }
    var autoSteps by rememberSaveable {
        mutableStateOf(
            habit
                ?.auto
                ?.takeIf { it.metric == Metric.Steps }
                ?.atLeast
                ?.toInt()
                ?.toString() ?: "10000",
        )
    }
    var autoHours by rememberSaveable {
        mutableStateOf(
            habit
                ?.auto
                ?.takeIf { it.metric == Metric.Sleep }
                ?.atLeast
                ?.toString() ?: "7",
        )
    }
    var tried by rememberSaveable { mutableStateOf(false) }

    fun schedule(): Schedule =
        when (choice) {
            ScheduleChoice.Daily -> Schedule.Daily
            ScheduleChoice.Weekdays -> Schedule.Weekdays(days.toSet())
            ScheduleChoice.PerWeek -> Schedule.PerWeek(times)
        }

    fun autoGoal(): AutoGoal? =
        when (auto) {
            AutoChoice.None -> null
            AutoChoice.Steps -> autoSteps.toDoubleOrNull()?.let { AutoGoal(Metric.Steps, it) }
            AutoChoice.Sleep -> autoHours.replace(',', '.').toDoubleOrNull()?.let { AutoGoal(Metric.Sleep, it) }
        }
    val valid =
        name.isNotBlank() && (choice != ScheduleChoice.Weekdays || days.isNotEmpty()) && (auto == AutoChoice.None || autoGoal() != null)

    fun save() {
        tried = true
        if (!valid) return
        val base = habit ?: Habit.create(UUID.randomUUID().toString(), name.trim(), schedule(), today)
        onSave(base.copy(name = name.trim(), target = target, reminder = reminder, auto = autoGoal()).withSchedule(schedule(), today))
    }

    Scaffold(
        modifier = modifier.imePadding(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (habit == null) R.string.new_habit else R.string.edit_habit)) },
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
            TesseraTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.habit_name)) },
                singleLine = true,
                isError = tried && name.isBlank(),
                supportingText = if (tried && name.isBlank()) ({ Text(stringResource(R.string.name_needed)) }) else null,
                modifier = Modifier.fillMaxWidth(),
            )
            Section(stringResource(R.string.how_often))
            Column(Modifier.selectableGroup()) {
                ScheduleChoice.entries.forEach { c ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = choice == c, onClick = { choice = c }, role = Role.RadioButton)
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = choice == c, onClick = null)
                        Text(
                            stringResource(
                                when (c) {
                                    ScheduleChoice.Daily -> R.string.schedule_daily
                                    ScheduleChoice.Weekdays -> R.string.schedule_weekdays
                                    ScheduleChoice.PerWeek -> R.string.schedule_times_a_week
                                },
                            ),
                            modifier = Modifier.padding(start = 16.dp),
                        )
                    }
                }
            }
            if (choice == ScheduleChoice.Weekdays) {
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
            if (choice == ScheduleChoice.PerWeek) {
                Stepper(stringResource(R.string.days_a_week), times, 1..7) { times = it }
            }
            Stepper(stringResource(R.string.times_a_day), target, 1..20) { target = it }

            Section(stringResource(R.string.reminder))
            val reminderText =
                reminder?.let { LocalTime.of(it / 60, it % 60).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)) }
            val onText = stringResource(R.string.on)
            val offText = stringResource(R.string.off)
            Row(
                Modifier
                    .fillMaxWidth()
                    .selectable(selected = reminder != null, role = Role.Switch, onClick = {
                        if (reminder == null) pickingTime = true else reminder = null
                    })
                    .semantics { stateDescription = if (reminder != null) onText else offText },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.remind_me))
                    reminderText?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Switch(checked = reminder != null, onCheckedChange = null)
            }
            if (reminder != null) {
                TextButton(onClick = { pickingTime = true }) { Text(stringResource(R.string.change_time)) }
            }

            Section(stringResource(R.string.auto_done))
            Text(
                stringResource(R.string.auto_done_text),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(Modifier.selectableGroup()) {
                AutoChoice.entries.forEach { c ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = auto == c, onClick = { auto = c }, role = Role.RadioButton)
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = auto == c, onClick = null)
                        Text(
                            stringResource(
                                when (c) {
                                    AutoChoice.None -> R.string.auto_none
                                    AutoChoice.Steps -> R.string.auto_steps
                                    AutoChoice.Sleep -> R.string.auto_sleep
                                },
                            ),
                            modifier = Modifier.padding(start = 16.dp),
                        )
                    }
                }
            }
            when (auto) {
                AutoChoice.Steps -> {
                    TesseraTextField(
                        value = autoSteps,
                        onValueChange = { autoSteps = it.filter(Char::isDigit) },
                        label = { Text(stringResource(R.string.at_least_steps)) },
                        singleLine = true,
                        keyboardOptions = numberKeyboard,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                AutoChoice.Sleep -> {
                    TesseraTextField(
                        value = autoHours,
                        onValueChange = { autoHours = it },
                        label = { Text(stringResource(R.string.at_least_hours)) },
                        singleLine = true,
                        keyboardOptions = decimalKeyboard,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                AutoChoice.None -> {}
            }
        }
    }
    if (pickingTime) {
        val initial = reminder ?: (9 * 60)
        val picker = rememberTimePickerState(initialHour = initial / 60, initialMinute = initial % 60)
        AlertDialog(
            onDismissRequest = { pickingTime = false },
            confirmButton = {
                TextButton(onClick = {
                    reminder = picker.hour * 60 + picker.minute
                    pickingTime = false
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { pickingTime = false }) { Text(stringResource(R.string.cancel)) } },
            text = { TimePicker(picker) },
        )
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp).semantics { heading() },
    )
}

@Composable
private fun Stepper(
    label: String,
    value: Int,
    range: IntRange,
    onChange: (Int) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        OutlinedIconButton(onClick = { onChange(value - 1) }, enabled = value > range.first) {
            Icon(painterResource(R.drawable.ic_remove), stringResource(R.string.decrease, label))
        }
        Text(value.toString(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp))
        OutlinedIconButton(onClick = { onChange(value + 1) }, enabled = value < range.last) {
            Icon(painterResource(DesignR.drawable.ic_add), stringResource(R.string.increase, label))
        }
    }
}
