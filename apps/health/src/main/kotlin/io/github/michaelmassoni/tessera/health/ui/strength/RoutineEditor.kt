package io.github.michaelmassoni.tessera.health.ui.strength

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.core.design.TesseraTextField
import io.github.michaelmassoni.tessera.health.R
import io.github.michaelmassoni.tessera.health.engine.WeightUnit
import io.github.michaelmassoni.tessera.health.engine.strength.Exercise
import io.github.michaelmassoni.tessera.health.engine.strength.ExerciseEntry
import io.github.michaelmassoni.tessera.health.engine.strength.Previous
import io.github.michaelmassoni.tessera.health.engine.strength.Routine
import io.github.michaelmassoni.tessera.health.engine.strength.Routines.update
import io.github.michaelmassoni.tessera.health.engine.strength.SetType
import io.github.michaelmassoni.tessera.health.engine.strength.Supersets
import io.github.michaelmassoni.tessera.health.engine.strength.WorkSet
import io.github.michaelmassoni.tessera.health.engine.strength.moveBy
import kotlinx.serialization.json.Json
import io.github.michaelmassoni.tessera.core.design.R as DesignR

private val RoutineSaver =
    Saver<Routine, String>(
        save = { Json.encodeToString(Routine.serializer(), it) },
        restore = { Json.decodeFromString(Routine.serializer(), it) },
    )

/** Making or changing a routine (docs/health.md, Routine editor). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RoutineEditor(
    initial: Routine,
    isNew: Boolean,
    state: StrengthState,
    onBack: () -> Unit,
    onSave: (Routine) -> Unit,
    onCreateExercise: (Exercise) -> Unit,
    modifier: Modifier = Modifier,
) {
    var routine by rememberSaveable(stateSaver = RoutineSaver) { mutableStateOf(initial) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var replacing by rememberSaveable { mutableStateOf<Int?>(null) }
    var restFor by rememberSaveable { mutableStateOf<Int?>(null) }
    var supersetting by rememberSaveable { mutableStateOf<Int?>(null) }
    val unit = state.unit

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (isNew) R.string.new_routine else R.string.edit_routine)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(DesignR.drawable.ic_arrow_back), stringResource(R.string.back))
                    }
                },
                actions = {
                    Button(
                        onClick = { onSave(routine.copy(name = routine.name.trim())) },
                        enabled = routine.name.isNotBlank() && routine.exercises.isNotEmpty(),
                        modifier = Modifier.padding(end = 8.dp),
                    ) { Text(stringResource(R.string.save)) }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).imePadding(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxWidth(), contentPadding = PaddingValues(bottom = 32.dp)) {
                item {
                    TesseraTextField(
                        value = routine.name,
                        onValueChange = { routine = routine.copy(name = it) },
                        label = { Text(stringResource(R.string.routine_name)) },
                        textStyle = MaterialTheme.typography.titleLarge,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                    )
                    HorizontalDivider()
                }
                val numbers = Supersets.numbers(routine.exercises)
                itemsIndexed(routine.exercises, key = { i, e -> "$i:${e.exerciseId}" }) { i, entry ->
                    PlanBlock(
                        entry = entry,
                        exercise = state.library.of(entry.exerciseId),
                        previous = Previous.sets(state.data.sessions, entry.exerciseId),
                        superset = entry.superset?.let { numbers[it] },
                        canSuperset = routine.exercises.size > 1,
                        onSuperset = { supersetting = i },
                        onLeaveSuperset = { routine = routine.copy(exercises = Supersets.leave(routine.exercises, i)) },
                        unit = unit,
                        first = i == 0,
                        last = i == routine.exercises.lastIndex,
                        onChange = { change -> routine = routine.update(i, change) },
                        onMove = { by -> routine = routine.copy(exercises = routine.exercises.moveBy(i, by)) },
                        onReplace = { replacing = i },
                        onRemove = {
                            routine =
                                routine.copy(
                                    exercises =
                                        Supersets.tidy(
                                            routine.exercises.filterIndexed {
                                                j,
                                                _,
                                                ->
                                                j != i
                                            },
                                        ),
                                )
                        },
                        onRest = { restFor = i },
                    )
                }
                item {
                    Button(
                        onClick = { picking = true },
                        modifier = Modifier.fillMaxWidth().padding(16.dp).height(52.dp),
                    ) {
                        Icon(painterResource(DesignR.drawable.ic_add), contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.add_exercises))
                    }
                }
            }
        }
    }

    if (picking || replacing != null) {
        ExercisePickerDialog(
            state = state,
            multiple = replacing == null,
            onAdd = { chosen ->
                val at = replacing
                routine =
                    if (at != null) {
                        routine.update(at) { it.copy(exerciseId = chosen.first()) }
                    } else {
                        routine.copy(
                            exercises =
                                routine.exercises +
                                    chosen.map {
                                        ExerciseEntry(
                                            exerciseId = it,
                                            sets = List(DEFAULT_SETS) { WorkSet() },
                                            restSeconds = state.data.settings.defaultRest,
                                        )
                                    },
                        )
                    }
                picking = false
                replacing = null
            },
            onCreate = onCreateExercise,
            onDismiss = {
                picking = false
                replacing = null
            },
        )
    }
    supersetting?.takeIf { it in routine.exercises.indices }?.let { i ->
        SupersetSheet(
            exercises = routine.exercises,
            index = i,
            library = state.library,
            onPick = { other ->
                supersetting = null
                routine = routine.copy(exercises = Supersets.join(routine.exercises, i, other))
            },
            onDismiss = { supersetting = null },
        )
    }
    restFor?.let { i ->
        RestDialog(
            current = routine.exercises.getOrNull(i)?.restSeconds ?: 0,
            onChoose = { seconds ->
                routine = routine.update(i) { it.copy(restSeconds = seconds) }
                restFor = null
            },
            onDismiss = { restFor = null },
        )
    }
}

private const val DEFAULT_SETS = 3

@Composable
private fun PlanBlock(
    entry: ExerciseEntry,
    exercise: Exercise,
    previous: List<WorkSet>,
    superset: Int?,
    canSuperset: Boolean,
    onSuperset: () -> Unit,
    onLeaveSuperset: () -> Unit,
    unit: WeightUnit,
    first: Boolean,
    last: Boolean,
    onChange: ((ExerciseEntry) -> ExerciseEntry) -> Unit,
    onMove: (Int) -> Unit,
    onReplace: () -> Unit,
    onRemove: () -> Unit,
    onRest: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.padding(top = 12.dp)) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            ExercisePhoto(exercise, size = 40.dp)
            Text(
                exercise.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f).padding(start = 12.dp),
            )
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(painterResource(DesignR.drawable.ic_more_vert), stringResource(R.string.exercise_options, exercise.name))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (!first) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.move_earlier)) }, onClick = {
                            menu = false
                            onMove(-1)
                        })
                    }
                    if (!last) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.move_later)) }, onClick = {
                            menu = false
                            onMove(1)
                        })
                    }
                    DropdownMenuItem(text = { Text(stringResource(R.string.replace_exercise)) }, onClick = {
                        menu = false
                        onReplace()
                    })
                    if (superset != null) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.remove_from_superset)) }, onClick = {
                            menu = false
                            onLeaveSuperset()
                        })
                    } else if (canSuperset) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.add_to_superset)) }, onClick = {
                            menu = false
                            onSuperset()
                        })
                    }
                    DropdownMenuItem(text = { Text(stringResource(R.string.remove_exercise)) }, onClick = {
                        menu = false
                        onRemove()
                    })
                }
            }
        }
        Row(
            Modifier.padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (superset != null) SupersetLabel(superset)
            AssistChip(
                onClick = onRest,
                label = { Text(stringResource(R.string.rest_chip, restText(entry.restSeconds))) },
                leadingIcon = {
                    Icon(
                        painterResource(DesignR.drawable.ic_timer),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
                modifier = Modifier.semanticsLabel(stringResource(R.string.rest_for, exercise.name, restText(entry.restSeconds))),
            )
        }
        TesseraTextField(
            value = entry.note,
            onValueChange = { text -> onChange { it.copy(note = text) } },
            placeholder = { Text(stringResource(R.string.routine_note_placeholder)) },
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = 16.dp,
                        vertical = 4.dp,
                    ).semanticsLabel(stringResource(R.string.routine_note_for, exercise.name)),
        )
        val style = MaterialTheme.typography.labelMedium
        val color = MaterialTheme.colorScheme.onSurfaceVariant
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(COLUMN_GAP),
        ) {
            Text(
                stringResource(R.string.col_set),
                style = style,
                color = color,
                modifier = Modifier.width(SET_WIDTH),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.weight(1f))
            columns(exercise.kind, unit).forEach {
                Text(it, style = style, color = color, modifier = Modifier.width(FIELD_WIDTH), textAlign = TextAlign.Center)
            }
        }
        var working = 0
        entry.sets.forEachIndexed { j, set ->
            val number = if (set.type == SetType.Warmup) 0 else ++working
            PlanSetRow(
                exercise = exercise,
                number = number,
                position = j + 1,
                set = set,
                hint = previous.getOrNull(j),
                unit = unit,
                onChange = { next -> onChange { e -> e.copy(sets = e.sets.mapIndexed { k, s -> if (k == j) next else s }) } },
                onRemove = { onChange { e -> e.copy(sets = e.sets.filterIndexed { k, _ -> k != j }) } },
            )
        }
        FilledTonalButton(
            onClick = {
                onChange { e ->
                    val last = e.sets.lastOrNull()
                    e.copy(sets = e.sets + (last?.copy(type = if (last.type == SetType.Warmup) SetType.Normal else last.type) ?: WorkSet()))
                }
            },
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = 16.dp,
                        vertical = 4.dp,
                    ).semanticsLabel(stringResource(R.string.add_set_to, exercise.name)),
        ) {
            Icon(painterResource(DesignR.drawable.ic_add), contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.add_set))
        }
    }
}

@Composable
private fun PlanSetRow(
    exercise: Exercise,
    number: Int,
    position: Int,
    set: WorkSet,
    hint: WorkSet?,
    unit: WeightUnit,
    onChange: (WorkSet) -> Unit,
    onRemove: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(COLUMN_GAP),
    ) {
        Box {
            Surface(
                onClick = { menu = true },
                shape = MaterialTheme.shapes.medium,
                color = Color.Transparent,
                modifier = Modifier.size(SET_WIDTH).semanticsLabel(stringResource(R.string.set_options, exercise.name, position)),
            ) {
                Box(
                    Modifier.padding(4.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.medium),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        setTypeLetter(set.type) ?: number.toString(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (set.type == SetType.Normal) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.tertiary,
                    )
                }
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                SetType.entries.forEach { type ->
                    DropdownMenuItem(text = { Text(setTypeName(type)) }, onClick = {
                        menu = false
                        onChange(set.copy(type = type))
                    })
                }
                HorizontalDivider()
                DropdownMenuItem(text = { Text(stringResource(R.string.remove_set)) }, onClick = {
                    menu = false
                    onRemove()
                })
            }
        }
        Spacer(Modifier.weight(1f))
        fields(exercise.kind).forEach { field ->
            SetField(
                value = field.text(set, unit),
                hint = field.text(hint, unit),
                label = fieldLabel(field, exercise.name, position),
                keyboard =
                    if (field ==
                        Field.Reps
                    ) {
                        KeyboardType.Number
                    } else if (field == Field.Time) {
                        KeyboardType.Text
                    } else {
                        KeyboardType.Decimal
                    },
                onValue = { onChange(field.apply(set, it, unit)) },
                done = false,
            )
        }
    }
}
