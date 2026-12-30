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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.health.R
import io.github.michaelmassoni.tessera.health.engine.Dashboard
import io.github.michaelmassoni.tessera.health.engine.DoseKey
import io.github.michaelmassoni.tessera.health.engine.DoseStatus
import io.github.michaelmassoni.tessera.health.engine.HabitProgress
import io.github.michaelmassoni.tessera.health.engine.Metric
import io.github.michaelmassoni.tessera.health.engine.Prefs
import io.github.michaelmassoni.tessera.health.engine.Recaps
import io.github.michaelmassoni.tessera.health.engine.WorkoutType
import io.github.michaelmassoni.tessera.health.engine.resetDashboard
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** Today: the tiles, Log and Start, and today's habits (docs/health.md, Today). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TodayScreen(
    state: HealthState,
    snackbar: SnackbarHostState,
    onOpen: (String) -> Unit,
    onHabits: () -> Unit,
    onMedications: () -> Unit,
    onMedication: (String) -> Unit,
    onFixCritical: () -> Unit,
    onAnswer: (List<DoseKey>, DoseStatus?) -> Unit,
    onTake: (String) -> Unit,
    editing: Boolean,
    onEditing: (Boolean) -> Unit,
    onPrefs: ((Prefs) -> Prefs) -> Unit,
    onLog: () -> Unit,
    onStart: () -> Unit,
    onWorkout: () -> Unit,
    onStrength: () -> Unit,
    onAdd: (AddTarget) -> Unit,
    onCheckIn: (String, Int) -> Unit,
    onConnect: () -> Unit,
    onCountSteps: (Boolean) -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
    onRecap: () -> Unit = {},
) {
    val tiles = shownTiles(state)
    val groups = Dashboard.groups(tiles)
    val editor = remember { TileEditor() }
    editor.tiles = tiles
    editor.onChange = onPrefs
    var origin by remember { mutableStateOf(Offset.Zero) }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    IconButton(onClick = onSettings) {
                        Icon(painterResource(DesignR.drawable.ic_settings), stringResource(R.string.settings))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }) {
            LazyVerticalStaggeredGrid(
                columns = StaggeredGridCells.Adaptive(minSize = 340.dp),
                contentPadding =
                    PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = padding.calculateTopPadding() + 8.dp,
                        bottom = padding.calculateBottomPadding() + 24.dp,
                    ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalItemSpacing = if (editing) 16.dp else 8.dp,
                modifier = Modifier.fillMaxSize(),
            ) {
                val full = StaggeredGridItemSpan.FullLine
                if (!editing) {
                    if (state.connect in setOf(ConnectState.NeedsPermission, ConnectState.NeedsInstall, ConnectState.Unavailable)) {
                        item(span = full) { ConnectCard(state.connect, onConnect) }
                    }
                    if (state.offerSteps && state.connect == ConnectState.Ready) {
                        item(span = full) { StepsOffer(onCountSteps) }
                    }
                    state.data.workout?.let { workout ->
                        item(span = full) { WorkoutCard(workoutName(workout.type), workoutIcon(workout.type), onWorkout) }
                    }
                    state.strength.data.active?.let { active ->
                        item(span = full) { WorkoutCard(active.title, R.drawable.ic_fitness_center, onStrength) }
                    }
                }
                item(span = full) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
                        Text(
                            stringResource(R.string.today),
                            style = MaterialTheme.typography.headlineSmall,
                            modifier = Modifier.weight(1f).semantics { heading() },
                        )
                        if (editing) {
                            TextButton(onClick = { onPrefs { it.resetDashboard() } }) { Text(stringResource(R.string.reset)) }
                            Button(onClick = { onEditing(false) }) { Text(stringResource(R.string.done)) }
                        } else {
                            FilledTonalButton(onClick = { onEditing(true) }, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
                                Icon(painterResource(DesignR.drawable.ic_edit), null, Modifier.size(ButtonDefaults.IconSize))
                                Text(stringResource(R.string.edit), Modifier.padding(start = ButtonDefaults.IconSpacing))
                            }
                        }
                    }
                }
                items(groups) { group ->
                    TileGroupView(group, tile = { spec, mod ->
                        if (editing) {
                            EditableTile(spec, state, editor, mod)
                        } else {
                            TileView(spec, state, onClick = { onOpen(spec.key) }, modifier = mod)
                        }
                    })
                }
                if (editing) {
                    item(span = full) { AddTiles(state, editor) }
                } else {
                    item(span = full) {
                        Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            FilledTonalButton(onClick = onLog, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) {
                                Icon(painterResource(DesignR.drawable.ic_add), null, Modifier.size(ButtonDefaults.IconSize))
                                Text(stringResource(R.string.log), Modifier.padding(start = ButtonDefaults.IconSpacing))
                            }
                            FilledTonalButton(onClick = onStart, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) {
                                Icon(painterResource(R.drawable.ic_directions_run), null, Modifier.size(ButtonDefaults.IconSize))
                                Text(stringResource(R.string.start), Modifier.padding(start = ButtonDefaults.IconSpacing))
                            }
                        }
                    }
                    state.critical?.let { problem ->
                        item(span = full) { CriticalCard(problem, onFixCritical) }
                    }
                    if (state.medications.medications.isNotEmpty()) {
                        item(span = full) {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                                shape = MaterialTheme.shapes.extraLarge,
                            ) {
                                MedicationsToday(
                                    state,
                                    onAll = onMedications,
                                    onAnswer = onAnswer,
                                    onTake = onTake,
                                    onOpen = onMedication,
                                    modifier = Modifier.padding(vertical = 8.dp),
                                )
                            }
                        }
                    }
                    item(span = full) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                            shape = MaterialTheme.shapes.extraLarge,
                        ) {
                            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).padding(bottom = 8.dp)) {
                                HabitsToday(state, onHabits = onHabits, onNew = { onAdd(AddTarget.Habit) }, onCheckIn = onCheckIn)
                            }
                        }
                    }
                    item(span = full) {
                        // Last week's summary (docs/health.md, Weekly summary).
                        Card(
                            onClick = onRecap,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                            shape = MaterialTheme.shapes.extraLarge,
                        ) {
                            ListItem(
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                leadingContent = {
                                    Icon(painterResource(DesignR.drawable.ic_view_week), null, tint = MaterialTheme.colorScheme.primary)
                                },
                                supportingContent = {
                                    Text(stringResource(R.string.recap_card_text, weekRange(Recaps.lastWeek(state.today))))
                                },
                                trailingContent = { Icon(painterResource(DesignR.drawable.ic_chevron_right), null) },
                            ) { Text(stringResource(R.string.recap_title)) }
                        }
                    }
                }
            }
            if (editing) DragGhost(editor, state, origin)
        }
    }
}

@Composable
private fun WorkoutCard(
    name: String,
    icon: Int,
    onOpen: () -> Unit,
) {
    Card(
        onClick = onOpen,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(icon), null)
            Text(
                stringResource(R.string.workout_running, name),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f).padding(start = 16.dp),
            )
            Button(onClick = onOpen) { Text(stringResource(R.string.workout_open)) }
        }
    }
}

/** Log: what can be entered by hand (docs/health.md, Today). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LogSheet(
    state: HealthState,
    onAdd: (AddTarget) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        LogList(state, onAdd)
    }
}

@Composable
internal fun LogList(
    state: HealthState,
    onAdd: (AddTarget) -> Unit,
) {
    Column(Modifier.padding(bottom = 16.dp)) {
        Text(
            stringResource(R.string.log),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp).semantics { heading() },
        )
        val quick =
            if (state.connect == ConnectState.Ready) {
                LOG_METRICS
            } else {
                emptyList()
            }
        val colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
        quick.forEach { metric ->
            ListItem(
                onClick = { onAdd(AddTarget.Series(metric.key)) },
                leadingContent = { Icon(painterResource(metricIcon(metric)), null) },
                colors = colors,
            ) { Text(if (metric == Metric.Exercise) stringResource(R.string.workout_other) else metricName(metric)) }
        }
        ListItem(
            onClick = { onAdd(AddTarget.More) },
            leadingContent = { Icon(painterResource(DesignR.drawable.ic_tune), null) },
            colors = colors,
        ) { Text(stringResource(R.string.add_other)) }
        ListItem(
            onClick = { onAdd(AddTarget.Habit) },
            leadingContent = { Icon(painterResource(DesignR.drawable.ic_check_circle), null) },
            colors = colors,
        ) { Text(stringResource(R.string.new_habit)) }
        ListItem(
            onClick = { onAdd(AddTarget.Medication) },
            leadingContent = { Icon(painterResource(R.drawable.ic_pill), null) },
            colors = colors,
        ) { Text(stringResource(R.string.new_medication)) }
    }
}

@Composable
private fun ConnectCard(
    connect: ConnectState,
    onConnect: () -> Unit,
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(if (connect == ConnectState.NeedsPermission) R.string.connect_title else R.string.no_connect_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(
                    when (connect) {
                        ConnectState.NeedsPermission -> R.string.connect_text
                        ConnectState.NeedsInstall -> R.string.install_connect_text
                        else -> R.string.no_connect_text
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (connect != ConnectState.Unavailable) {
                Button(onClick = onConnect, modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(if (connect == ConnectState.NeedsPermission) R.string.connect else R.string.install_connect))
                }
            }
        }
    }
}

@Composable
private fun StepsOffer(onCountSteps: (Boolean) -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.count_steps_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.count_steps_text), style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { onCountSteps(false) }) { Text(stringResource(R.string.not_now)) }
                Button(onClick = { onCountSteps(true) }) { Text(stringResource(R.string.count_steps)) }
            }
        }
    }
}

@Composable
private fun HabitsToday(
    state: HealthState,
    onHabits: () -> Unit,
    onNew: () -> Unit,
    onCheckIn: (String, Int) -> Unit,
) {
    val habits = state.data.habits.filterNot { it.archived }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.habits),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            TextButton(onClick = if (habits.isEmpty()) onNew else onHabits) {
                Text(stringResource(if (habits.isEmpty()) R.string.new_habit else R.string.all_habits))
            }
        }
        if (habits.isEmpty()) {
            Text(
                stringResource(R.string.no_habits),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            val metricDays = { h: io.github.michaelmassoni.tessera.health.engine.Habit ->
                h.auto?.let { state.series(it.metric).days }.orEmpty()
            }
            val today =
                habits.filter {
                    val p = HabitProgress(it, state.data.checkIns, metricDays(it))
                    p.onToday(state.today)
                }
            if (today.isEmpty()) {
                Text(
                    stringResource(R.string.no_habits_today),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                today.forEach { habit ->
                    val progress = HabitProgress(habit, state.data.checkIns, metricDays(habit))
                    val done = progress.done(state.today)
                    val count = progress.count(state.today)
                    val doneText = stringResource(R.string.done_today)
                    val notDoneText = stringResource(R.string.not_done_today)
                    val week = progress.week(state.today)
                    val label =
                        when {
                            habit.target > 1 -> stringResource(R.string.habit_count, habit.name, count, habit.target)
                            week != null -> stringResource(R.string.habit_count, habit.name, week.first, week.second)
                            else -> habit.name
                        }
                    FilterChip(
                        selected = done,
                        onClick = { onCheckIn(habit.id, if (done && habit.target == 1 && count > 0) -1 else 1) },
                        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingIcon =
                            if (done) {
                                (
                                    {
                                        Icon(
                                            painterResource(DesignR.drawable.ic_check),
                                            null,
                                            Modifier.size(18.dp),
                                        )
                                    }
                                )
                            } else {
                                null
                            },
                        modifier =
                            Modifier.semantics {
                                stateDescription = if (done) doneText else notDoneText
                            },
                    )
                }
            }
        }
    }
}
