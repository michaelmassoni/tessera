package io.github.michaelmassoni.tessera.health.ui.strength

import android.view.WindowInsetsController
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import io.github.michaelmassoni.tessera.core.design.TesseraSearchTopBar
import io.github.michaelmassoni.tessera.core.design.TesseraTextField
import io.github.michaelmassoni.tessera.health.R
import io.github.michaelmassoni.tessera.health.engine.strength.Exercise
import io.github.michaelmassoni.tessera.health.engine.strength.ExerciseKind
import io.github.michaelmassoni.tessera.health.engine.strength.Library
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** The exercise picker as a full-screen dialog: adds the chosen exercises, in the order tapped. */
@Composable
internal fun ExercisePickerDialog(
    state: StrengthState,
    multiple: Boolean,
    onAdd: (List<String>) -> Unit,
    onCreate: (Exercise) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        // The dialog has its own window: its system bar icons follow the theme, as the app's do.
        val view = LocalView.current
        val light = MaterialTheme.colorScheme.surface.luminance() > 0.5f
        SideEffect {
            val bars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            (view.parent as? DialogWindowProvider)?.window?.insetsController?.setSystemBarsAppearance(if (light) bars else 0, bars)
        }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            ExercisePicker(state, multiple, onAdd, onCreate, onDismiss)
        }
    }
}

/** The picker itself (docs/health.md, Exercise picker). */
@Composable
internal fun ExercisePicker(
    state: StrengthState,
    multiple: Boolean,
    onAdd: (List<String>) -> Unit,
    onCreate: (Exercise) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var equipment by rememberSaveable { mutableStateOf<String?>(null) }
    var muscle by rememberSaveable { mutableStateOf<String?>(null) }
    var chosen by rememberSaveable { mutableStateOf(listOf<String>()) }
    var creating by rememberSaveable { mutableStateOf(false) }
    val library = state.library
    val filtering = query.isNotBlank() || equipment != null || muscle != null
    val results = remember(library, query, equipment, muscle) { library.search(query, equipment, muscle) }
    val recent = remember(library, state.data.sessions) { library.recent(state.data.sessions).take(RECENT) }

    fun tap(id: String) {
        if (!multiple) {
            onAdd(listOf(id))
            return
        }
        chosen = if (id in chosen) chosen - id else chosen + id
    }

    Column(modifier.fillMaxSize()) {
        TesseraSearchTopBar(
            query = query,
            onQuery = { query = it },
            placeholder = stringResource(R.string.search_exercises),
            onBack = onBack,
            action = {
                IconButton(onClick = { creating = true }) {
                    Icon(painterResource(DesignR.drawable.ic_add), stringResource(R.string.new_exercise))
                }
            },
        )
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            ChoiceChip(
                label = equipment?.let { equipmentName(it) } ?: stringResource(R.string.all_equipment),
                selected = equipment != null,
                choices = Library.EQUIPMENT,
                name = { equipmentName(it) },
                onChoose = { equipment = it },
                allLabel = stringResource(R.string.all_equipment),
            )
            Spacer(Modifier.size(8.dp))
            ChoiceChip(
                label = muscle?.let { muscleName(it) } ?: stringResource(R.string.all_muscles),
                selected = muscle != null,
                choices = Library.MUSCLES,
                name = { muscleName(it) },
                onChoose = { muscle = it },
                allLabel = stringResource(R.string.all_muscles),
            )
        }
        Box(Modifier.weight(1f)) {
            val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottom + 96.dp)) {
                if (!filtering && recent.isNotEmpty()) {
                    item { Heading(stringResource(R.string.recent_exercises)) }
                    items(recent, key = { "recent:" + it.id }) { e -> ExerciseRow(e, e.id in chosen, multiple) { tap(e.id) } }
                    item { Heading(stringResource(R.string.all_exercises)) }
                }
                if (results.isEmpty()) {
                    item {
                        Text(
                            stringResource(R.string.no_exercises_found),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(24.dp),
                        )
                    }
                }
                items(results, key = { it.id }) { e -> ExerciseRow(e, e.id in chosen, multiple) { tap(e.id) } }
            }
            if (chosen.isNotEmpty()) {
                Button(
                    onClick = { onAdd(chosen) },
                    modifier =
                        Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(16.dp)
                            .fillMaxWidth()
                            .height(56.dp),
                ) {
                    Text(stringResource(R.string.add_exercises_count, chosen.size))
                }
            }
        }
    }

    if (creating) {
        NewExerciseDialog(
            taken = library.all.map { it.id }.toSet(),
            initialName = query,
            onCreate = {
                creating = false
                onCreate(it)
                tap(it.id)
            },
            onDismiss = { creating = false },
        )
    }
}

private const val RECENT = 8

@Composable
private fun Heading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp).semantics { heading() },
    )
}

@Composable
private fun ExerciseRow(
    exercise: Exercise,
    chosen: Boolean,
    multiple: Boolean,
    onTap: () -> Unit,
) {
    ListItem(
        selected = chosen,
        onClick = onTap,
        supportingContent = {
            Text(
                listOfNotNull(
                    exercise.primary.firstOrNull()?.let { muscleName(it) },
                    equipmentName(exercise.equipment),
                ).joinToString(" · "),
            )
        },
        leadingContent = { ExercisePhoto(exercise) },
        trailingContent =
            if (chosen) {
                {
                    Icon(
                        painterResource(DesignR.drawable.ic_check_circle),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            } else {
                null
            },
        colors =
            ListItemDefaults.colors(
                containerColor = if (chosen) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
            ),
    ) { Text(exercise.name) }
}

@Composable
private fun ChoiceChip(
    label: String,
    selected: Boolean,
    choices: List<String>,
    name: @Composable (String) -> String,
    onChoose: (String?) -> Unit,
    allLabel: String,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = selected,
            onClick = { open = true },
            label = { Text(label) },
            trailingIcon = {
                Icon(
                    painterResource(DesignR.drawable.ic_expand_more),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(allLabel) }, onClick = {
                open = false
                onChoose(null)
            })
            choices.forEach { choice ->
                DropdownMenuItem(text = { Text(name(choice)) }, onClick = {
                    open = false
                    onChoose(choice)
                })
            }
        }
    }
}

/** A new exercise of the user's own: name, equipment, main muscle and type (which can't change later). */
@Composable
internal fun NewExerciseDialog(
    taken: Set<String>,
    initialName: String,
    onCreate: (Exercise) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initialName) }
    var equipment by rememberSaveable { mutableStateOf("barbell") }
    var muscle by rememberSaveable { mutableStateOf("chest") }
    var kind by rememberSaveable { mutableStateOf(ExerciseKind.Weight) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.new_exercise)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                TesseraTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.exercise_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(Modifier.padding(vertical = 12.dp)) {
                    ChoiceChip(equipmentName(equipment), true, Library.EQUIPMENT, {
                        equipmentName(it)
                    }, { equipment = it ?: "other" }, stringResource(R.string.equipment_other))
                    Spacer(Modifier.size(8.dp))
                    ChoiceChip(
                        muscleName(muscle),
                        true,
                        Library.MUSCLES,
                        { muscleName(it) },
                        { muscle = it ?: "chest" },
                        stringResource(R.string.muscle_other),
                    )
                }
                Text(stringResource(R.string.exercise_type), style = MaterialTheme.typography.titleSmall)
                Column(Modifier.selectableGroup()) {
                    ExerciseKind.entries.forEach { k ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .selectable(selected = k == kind, role = Role.RadioButton, onClick = { kind = k }),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = k == kind, onClick = null)
                            Text(kindName(k), modifier = Modifier.padding(start = 12.dp))
                        }
                    }
                }
                Text(
                    stringResource(R.string.exercise_type_fixed),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = {
                    onCreate(
                        Exercise(
                            id = Library.customId(name, taken),
                            name = name.trim(),
                            equipment = equipment,
                            primary = listOf(muscle),
                            kind = kind,
                            custom = true,
                        ),
                    )
                },
            ) { Text(stringResource(R.string.create)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
