package io.github.michaelmassoni.tessera.health.ui.strength

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.health.R
import io.github.michaelmassoni.tessera.health.engine.WorkoutType
import io.github.michaelmassoni.tessera.health.engine.strength.Routine
import io.github.michaelmassoni.tessera.health.ui.workoutIcon
import io.github.michaelmassoni.tessera.health.ui.workoutName
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** What the Workout page's buttons do. */
interface WorkoutHomeActions {
    fun startEmpty()

    fun startRoutine(routine: Routine)

    fun newRoutine()

    fun editRoutine(id: String)

    fun duplicateRoutine(routine: Routine)

    fun deleteRoutine(id: String)

    fun startTimed(type: WorkoutType)

    fun resume()

    fun discardActive()

    fun history()
}

/** The Workout page (docs/health.md, Strength workouts): start a workout, the routines, timed activity. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WorkoutHome(
    state: StrengthState,
    onBack: () -> Unit,
    actions: WorkoutHomeActions,
    modifier: Modifier = Modifier,
) {
    // A start waiting on the workout in progress: null, "" for an empty workout, or a routine's id.
    var pendingStart by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    val active = state.data.active

    fun start(routine: Routine?) {
        if (active != null) {
            pendingStart = routine?.id ?: ""
        } else if (routine == null) {
            actions.startEmpty()
        } else {
            actions.startRoutine(routine)
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.workout_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(DesignR.drawable.ic_arrow_back), stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                Modifier.widthIn(max = 640.dp).fillMaxWidth(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (active != null) {
                    item {
                        Card(
                            onClick = actions::resume,
                            colors =
                                CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                ),
                            shape = MaterialTheme.shapes.extraLarge,
                        ) {
                            Row(
                                Modifier.padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(painterResource(R.drawable.ic_fitness_center), contentDescription = null)
                                Text(
                                    stringResource(R.string.workout_in_progress, active.title),
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
                                )
                                Button(onClick = actions::resume) { Text(stringResource(R.string.resume)) }
                            }
                        }
                    }
                }
                item {
                    FilledTonalButton(
                        onClick = { start(null) },
                        modifier = Modifier.fillMaxWidth().height(64.dp),
                        shape = MaterialTheme.shapes.large,
                        contentPadding = PaddingValues(horizontal = 20.dp),
                    ) {
                        Icon(painterResource(DesignR.drawable.ic_add), contentDescription = null)
                        Text(
                            stringResource(R.string.start_empty_workout),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f).padding(start = 12.dp),
                        )
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.routines),
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.weight(1f).semantics { heading() },
                        )
                        TextButton(onClick = actions::newRoutine) {
                            Icon(painterResource(DesignR.drawable.ic_add), contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(8.dp))
                            Text(stringResource(R.string.new_routine))
                        }
                    }
                }
                if (state.data.routines.isEmpty()) {
                    item {
                        Text(
                            stringResource(R.string.no_routines),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(state.data.routines, key = { it.id }) { routine ->
                    RoutineCard(
                        routine = routine,
                        state = state,
                        onStart = { start(routine) },
                        onEdit = { actions.editRoutine(routine.id) },
                        onDuplicate = { actions.duplicateRoutine(routine) },
                        onDelete = { deleting = routine.id },
                    )
                }
                item {
                    Text(
                        stringResource(R.string.timed_activity),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(top = 12.dp).semantics { heading() },
                    )
                }
                item {
                    Card(
                        shape = MaterialTheme.shapes.extraLarge,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    ) {
                        TIMED.forEach { type ->
                            ListItem(
                                onClick = { actions.startTimed(type) },
                                leadingContent = { Icon(painterResource(workoutIcon(type)), contentDescription = null) },
                                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                            ) { Text(workoutName(type)) }
                        }
                    }
                }
                item {
                    Card(
                        shape = MaterialTheme.shapes.extraLarge,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    ) {
                        ListItem(
                            onClick = actions::history,
                            supportingContent = { Text(pluralWorkouts(state.data.sessions.size)) },
                            leadingContent = { Icon(painterResource(DesignR.drawable.ic_history), contentDescription = null) },
                            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        ) { Text(stringResource(R.string.history)) }
                    }
                }
            }
        }
    }

    pendingStart?.let { id ->
        AlertDialog(
            onDismissRequest = { pendingStart = null },
            title = { Text(stringResource(R.string.workout_already_running)) },
            text = { Text(stringResource(R.string.workout_already_running_text)) },
            confirmButton = {
                TextButton(onClick = {
                    pendingStart = null
                    actions.discardActive()
                    val routine = state.data.routines.firstOrNull { it.id == id }
                    if (routine == null) actions.startEmpty() else actions.startRoutine(routine)
                }) { Text(stringResource(R.string.discard_and_start)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    pendingStart = null
                    actions.resume()
                }) { Text(stringResource(R.string.resume)) }
            },
        )
    }
    deleting?.let { id ->
        val name =
            state.data.routines
                .firstOrNull { it.id == id }
                ?.name
                .orEmpty()
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.delete_routine_title, name)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    actions.deleteRoutine(id)
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** The timed workouts Start offers; strength is logged set by set instead. */
private val TIMED = WorkoutType.entries.filter { it != WorkoutType.Strength }

@Composable
private fun RoutineCard(
    routine: Routine,
    state: StrengthState,
    onStart: () -> Unit,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
) {
    val startLabel = stringResource(R.string.start_routine_named, routine.name)
    var menu by rememberSaveable { mutableStateOf(false) }
    OutlinedCard(shape = MaterialTheme.shapes.extraLarge) {
        Column(Modifier.padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    routine.name,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                Box {
                    IconButton(onClick = { menu = true }) {
                        Icon(painterResource(DesignR.drawable.ic_more_vert), stringResource(R.string.routine_options, routine.name))
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.edit)) }, onClick = {
                            menu = false
                            onEdit()
                        })
                        DropdownMenuItem(text = { Text(stringResource(R.string.duplicate)) }, onClick = {
                            menu = false
                            onDuplicate()
                        })
                        DropdownMenuItem(text = { Text(stringResource(R.string.delete)) }, onClick = {
                            menu = false
                            onDelete()
                        })
                    }
                }
            }
            Text(
                routine.exercises
                    .joinToString(", ") { state.library.of(it.exerciseId).name }
                    .ifEmpty { stringResource(R.string.no_exercises) },
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = 12.dp),
            )
            Button(
                onClick = onStart,
                modifier =
                    Modifier.fillMaxWidth().padding(top = 16.dp, end = 12.dp).height(48.dp).semantics {
                        contentDescription =
                            startLabel
                    },
            ) {
                Text(stringResource(R.string.start_routine))
            }
        }
    }
}
