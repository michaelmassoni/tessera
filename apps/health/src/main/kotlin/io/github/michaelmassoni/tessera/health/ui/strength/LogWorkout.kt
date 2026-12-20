package io.github.michaelmassoni.tessera.health.ui.strength

import android.media.RingtoneManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.core.design.TesseraTextField
import io.github.michaelmassoni.tessera.health.R
import io.github.michaelmassoni.tessera.health.engine.WeightUnit
import io.github.michaelmassoni.tessera.health.engine.strength.ActiveSession
import io.github.michaelmassoni.tessera.health.engine.strength.Exercise
import io.github.michaelmassoni.tessera.health.engine.strength.ExerciseEntry
import io.github.michaelmassoni.tessera.health.engine.strength.ExerciseKind
import io.github.michaelmassoni.tessera.health.engine.strength.Logging.addExercises
import io.github.michaelmassoni.tessera.health.engine.strength.Logging.addSet
import io.github.michaelmassoni.tessera.health.engine.strength.Logging.adjustRest
import io.github.michaelmassoni.tessera.health.engine.strength.Logging.doneSets
import io.github.michaelmassoni.tessera.health.engine.strength.Logging.moveExercise
import io.github.michaelmassoni.tessera.health.engine.strength.Logging.removeExercise
import io.github.michaelmassoni.tessera.health.engine.strength.Logging.removeSet
import io.github.michaelmassoni.tessera.health.engine.strength.Logging.replaceExercise
import io.github.michaelmassoni.tessera.health.engine.strength.Logging.rest
import io.github.michaelmassoni.tessera.health.engine.strength.Logging.setSet
import io.github.michaelmassoni.tessera.health.engine.strength.Logging.skipRest
import io.github.michaelmassoni.tessera.health.engine.strength.Logging.tick
import io.github.michaelmassoni.tessera.health.engine.strength.Logging.update
import io.github.michaelmassoni.tessera.health.engine.strength.Previous
import io.github.michaelmassoni.tessera.health.engine.strength.Record
import io.github.michaelmassoni.tessera.health.engine.strength.Records
import io.github.michaelmassoni.tessera.health.engine.strength.SetType
import io.github.michaelmassoni.tessera.health.engine.strength.Supersets
import io.github.michaelmassoni.tessera.health.engine.strength.Weights
import io.github.michaelmassoni.tessera.health.engine.strength.WorkSet
import io.github.michaelmassoni.tessera.health.ui.Tone
import io.github.michaelmassoni.tessera.health.ui.clock
import io.github.michaelmassoni.tessera.health.ui.colors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** A record banner: the exercise and what it broke. */
internal data class Banner(
    val exercise: Exercise,
    val records: List<Record>,
    val key: String,
)

/**
 * Logging a workout (docs/health.md, Logging a workout). [editing] is a finished workout opened
 * again: no timer or rest, and Save instead of Finish.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LogWorkout(
    session: ActiveSession,
    state: StrengthState,
    onChange: (ActiveSession) -> Unit,
    onBack: () -> Unit,
    onFinish: () -> Unit,
    onDiscard: () -> Unit,
    onOpenExercise: (String) -> Unit,
    onCreateExercise: (Exercise) -> Unit,
    modifier: Modifier = Modifier,
    editing: Boolean = false,
    now: () -> Long = System::currentTimeMillis,
) {
    var time by remember { mutableLongStateOf(now()) }
    LaunchedEffect(editing) {
        while (!editing) {
            time = now()
            delay(1000 - time % 1000)
        }
    }
    var picking by rememberSaveable { mutableStateOf(false) }
    var replacing by rememberSaveable { mutableStateOf<Int?>(null) }
    var supersetting by rememberSaveable { mutableStateOf<Int?>(null) }
    var restFor by rememberSaveable { mutableStateOf<Int?>(null) }
    var manualRest by rememberSaveable { mutableStateOf(false) }
    var discarding by rememberSaveable { mutableStateOf(false) }
    var banner by remember { mutableStateOf<Banner?>(null) }

    val unit = state.unit
    val library = state.library
    val history = remember(state.data.sessions, session.id) { state.data.sessions.filter { it.id != session.id } }
    val ids = session.exercises.map { it.exerciseId }.distinct()
    val bests = remember(history, ids, library) { ids.associateWith { Records.bests(history, it, library.of(it).kind) } }
    val previous = remember(history, ids) { ids.associateWith { Previous.sets(history, it) } }
    val live =
        session.exercises.map { e -> Records.live(bests[e.exerciseId].orEmpty(), e.sets, library.of(e.exerciseId).kind) }

    // A set that newly broke a record brings the banner, a haptic and (if allowed) a sound.
    val keys = live.flatMapIndexed { i, sets -> sets.flatMapIndexed { j, r -> r.map { "$i:$j:${it.type}" } } }.toSet()
    var seen by remember { mutableStateOf(keys) }
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val inspection = LocalInspectionMode.current
    LaunchedEffect(keys) {
        val fresh = keys - seen
        seen = keys
        val first = fresh.minOrNull() ?: return@LaunchedEffect
        val (i, j) = first.split(':').map { it.toIntOrNull() ?: 0 }
        val entry = session.exercises.getOrNull(i) ?: return@LaunchedEffect
        banner = Banner(library.of(entry.exerciseId), live[i][j], first)
        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
        if (state.data.settings.recordSound && !inspection) {
            val _ =
                runCatching {
                    RingtoneManager
                        .getRingtone(
                            context,
                            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                        )?.play()
                }
        }
    }
    LaunchedEffect(banner) {
        if (banner != null) {
            delay(BANNER_MS)
            banner = null
        }
    }

    val resting = !editing && (session.restUntil ?: 0) > time

    Box(modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(if (editing) R.string.edit_workout else R.string.log_workout)) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                painterResource(if (editing) DesignR.drawable.ic_arrow_back else DesignR.drawable.ic_expand_more),
                                stringResource(if (editing) R.string.back else R.string.minimise_workout),
                            )
                        }
                    },
                    actions = {
                        if (!editing) {
                            IconButton(onClick = { manualRest = true }) {
                                Icon(painterResource(DesignR.drawable.ic_timer), stringResource(R.string.rest_timer))
                            }
                        }
                        Button(onClick = onFinish, modifier = Modifier.padding(end = 8.dp)) {
                            Text(stringResource(if (editing) R.string.save else R.string.finish))
                        }
                    },
                )
            },
            bottomBar = {
                if (resting) {
                    RestBar(
                        until = session.restUntil ?: 0,
                        total = session.restTotal,
                        now = time,
                        onAdjust = { onChange(session.adjustRest(it, now())) },
                        onSkip = { onChange(session.skipRest()) },
                    )
                }
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding).imePadding(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    Modifier.widthIn(max = 720.dp).fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 32.dp),
                ) {
                    item {
                        Stats(
                            duration = if (editing) null else time - session.start,
                            volume = Records.volume(session.exercises, library),
                            sets = session.doneSets(),
                            unit = unit,
                        )
                        HorizontalDivider()
                    }
                    if (session.exercises.isEmpty()) {
                        item {
                            Column(
                                Modifier.fillMaxWidth().padding(top = 48.dp, bottom = 24.dp, start = 24.dp, end = 24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Icon(
                                    painterResource(R.drawable.ic_fitness_center),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(48.dp),
                                )
                                Text(
                                    stringResource(R.string.get_started),
                                    style = MaterialTheme.typography.titleLarge,
                                    modifier = Modifier.padding(top = 16.dp),
                                )
                                Text(
                                    stringResource(R.string.get_started_text),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                    val numbers = Supersets.numbers(session.exercises)
                    itemsIndexed(session.exercises, key = { i, e -> "$i:${e.exerciseId}" }) { i, entry ->
                        val exercise = library.of(entry.exerciseId)
                        ExerciseBlock(
                            entry = entry,
                            exercise = exercise,
                            previous = previous[entry.exerciseId].orEmpty(),
                            records = live.getOrNull(i).orEmpty(),
                            unit = unit,
                            editing = editing,
                            first = i == 0,
                            last = i == session.exercises.lastIndex,
                            superset = entry.superset?.let { numbers[it] },
                            canSuperset = session.exercises.size > 1,
                            onSuperset = { supersetting = i },
                            onLeaveSuperset = { onChange(session.copy(exercises = Supersets.leave(session.exercises, i))) },
                            onChange = { change -> onChange(session.update(i, change)) },
                            onSet = { j, set -> onChange(session.setSet(i, j, set)) },
                            onTick = { j, hint ->
                                val next = session.tick(i, j, hint, exercise.kind, now())
                                if (next != null) onChange(if (editing) next.skipRest() else next)
                            },
                            onAddSet = { onChange(session.addSet(i)) },
                            onRemoveSet = { j -> onChange(session.removeSet(i, j)) },
                            onOpen = { onOpenExercise(entry.exerciseId) },
                            onMove = { by -> onChange(session.moveExercise(i, by)) },
                            onReplace = { replacing = i },
                            onRest = { restFor = i },
                            onRemove = { onChange(session.removeExercise(i)) },
                        )
                    }
                    item {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(onClick = { picking = true }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                                Icon(painterResource(DesignR.drawable.ic_add), contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.add_exercise))
                            }
                            if (!editing) {
                                TextButton(
                                    onClick = { discarding = true },
                                    modifier = Modifier.fillMaxWidth().height(48.dp),
                                ) {
                                    Text(stringResource(R.string.discard_workout_button), color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = banner != null,
            enter = slideInVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) { -it },
            exit = slideOutVertically(MaterialTheme.motionScheme.fastSpatialSpec()) { -it },
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            banner?.let { RecordBanner(it, unit) }
        }
    }

    supersetting?.takeIf { it in session.exercises.indices }?.let { i ->
        SupersetSheet(
            exercises = session.exercises,
            index = i,
            library = library,
            onPick = { other ->
                supersetting = null
                onChange(session.copy(exercises = Supersets.join(session.exercises, i, other)))
            },
            onDismiss = { supersetting = null },
        )
    }
    if (picking || replacing != null) {
        ExercisePickerDialog(
            state = state,
            multiple = replacing == null,
            onAdd = { chosen ->
                val at = replacing
                onChange(
                    if (at !=
                        null
                    ) {
                        session.replaceExercise(at, chosen.first())
                    } else {
                        session.addExercises(chosen, state.data.settings.defaultRest)
                    },
                )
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
    restFor?.let { i ->
        RestDialog(
            current = session.exercises.getOrNull(i)?.restSeconds ?: 0,
            onChoose = { seconds ->
                onChange(session.update(i) { it.copy(restSeconds = seconds) })
                restFor = null
            },
            onDismiss = { restFor = null },
        )
    }
    if (manualRest) {
        RestDialog(
            current = session.restTotal.takeIf { resting } ?: 0,
            onChoose = { seconds ->
                onChange(if (seconds > 0) session.rest(seconds, now()) else session.skipRest())
                manualRest = false
            },
            onDismiss = { manualRest = false },
            title = R.string.start_rest_timer,
        )
    }
    if (discarding) {
        AlertDialog(
            onDismissRequest = { discarding = false },
            title = { Text(stringResource(R.string.discard_workout_title)) },
            text = { Text(stringResource(R.string.discard_workout_text)) },
            confirmButton = {
                TextButton(onClick = {
                    discarding = false
                    onDiscard()
                }) { Text(stringResource(R.string.discard)) }
            },
            dismissButton = { TextButton(onClick = { discarding = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

private const val BANNER_MS = 3000L

@Composable
private fun Stats(
    duration: Long?,
    volume: Double,
    sets: Int,
    unit: WeightUnit,
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        if (duration != null) {
            Stat(stringResource(R.string.duration), durationText(duration), Modifier.weight(1f), highlight = true)
        }
        Stat(stringResource(R.string.volume), weightText(volume, unit), Modifier.weight(1f))
        Stat(stringResource(R.string.sets), sets.toString(), Modifier.weight(1f))
    }
}

@Composable
internal fun Stat(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    highlight: Boolean = false,
) {
    Column(modifier.semantics(mergeDescendants = true) {}) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            color = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** One exercise in the workout: its header, chips, note and sets table. */
@Composable
private fun ExerciseBlock(
    entry: ExerciseEntry,
    exercise: Exercise,
    previous: List<WorkSet>,
    records: List<List<Record>>,
    unit: WeightUnit,
    editing: Boolean,
    first: Boolean,
    last: Boolean,
    superset: Int?,
    canSuperset: Boolean,
    onSuperset: () -> Unit,
    onLeaveSuperset: () -> Unit,
    onChange: ((ExerciseEntry) -> ExerciseEntry) -> Unit,
    onSet: (Int, WorkSet) -> Unit,
    onTick: (Int, WorkSet?) -> Unit,
    onAddSet: () -> Unit,
    onRemoveSet: (Int) -> Unit,
    onOpen: () -> Unit,
    onMove: (Int) -> Unit,
    onReplace: () -> Unit,
    onRest: () -> Unit,
    onRemove: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    var noting by rememberSaveable { mutableStateOf(entry.workoutNote.isNotEmpty()) }
    val matched = Previous.match(previous, entry.sets)
    val hints = Previous.hints(previous, entry)
    Column(Modifier.padding(top = 12.dp)) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).heightIn(min = 48.dp).clickable(onClick = onOpen),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExercisePhoto(exercise, size = 40.dp)
                Text(
                    exercise.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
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
            if (!editing) {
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
            if (!noting) {
                AssistChip(
                    onClick = { noting = true },
                    label = { Text(stringResource(R.string.note)) },
                    leadingIcon = {
                        Icon(
                            painterResource(DesignR.drawable.ic_notes),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    modifier = Modifier.semanticsLabel(stringResource(R.string.add_note_for, exercise.name)),
                )
            }
        }
        if (entry.note.isNotBlank()) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painterResource(DesignR.drawable.ic_push_pin),
                    contentDescription = stringResource(R.string.routine_note),
                    modifier = Modifier.size(20.dp),
                )
                Text(entry.note, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 12.dp))
            }
        }
        if (noting) {
            TesseraTextField(
                value = entry.workoutNote,
                onValueChange = { text -> onChange { it.copy(workoutNote = text) } },
                placeholder = { Text(stringResource(R.string.note_placeholder)) },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = 16.dp,
                            vertical = 4.dp,
                        ).semanticsLabel(stringResource(R.string.note_for, exercise.name)),
            )
        }
        SetHeader(exercise.kind, unit)
        var working = 0
        entry.sets.forEachIndexed { j, set ->
            val number = if (set.type == SetType.Warmup) 0 else ++working
            SetRow(
                exercise = exercise,
                number = number,
                position = j + 1,
                set = set,
                previous = matched.getOrNull(j),
                hint = hints.getOrNull(j),
                records = records.getOrNull(j).orEmpty(),
                unit = unit,
                onChange = { onSet(j, it) },
                onTick = { onTick(j, hints.getOrNull(j)) },
                onRemove = { onRemoveSet(j) },
            )
        }
        FilledTonalButton(
            onClick = onAddSet,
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

/** Replaces a control's spoken label (several exercises have the same chips and buttons). */
internal fun Modifier.semanticsLabel(label: String): Modifier = semantics { contentDescription = label }

internal val SET_WIDTH = 48.dp
internal val FIELD_WIDTH = 72.dp

// Between a set row's columns: tight, as in Hevy, so more sets fit on screen.
internal val COLUMN_GAP = 6.dp
private val CHECK_WIDTH = 48.dp

@Composable
private fun SetHeader(
    kind: ExerciseKind,
    unit: WeightUnit,
) {
    val style = MaterialTheme.typography.labelMedium
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(COLUMN_GAP),
    ) {
        Text(
            stringResource(R.string.col_set),
            style = style,
            color = color,
            modifier = Modifier.width(SET_WIDTH),
            textAlign = TextAlign.Center,
        )
        Text(stringResource(R.string.col_previous), style = style, color = color, modifier = Modifier.weight(1f))
        columns(kind, unit).forEach { label ->
            Text(label, style = style, color = color, modifier = Modifier.width(FIELD_WIDTH), textAlign = TextAlign.Center)
        }
        Icon(
            painterResource(DesignR.drawable.ic_check),
            contentDescription = null,
            tint = color,
            modifier = Modifier.width(CHECK_WIDTH).size(18.dp),
        )
    }
}

/** The input columns' headings: KG / REPS, +KG, −KG, TIME, KM. */
@Composable
internal fun columns(
    kind: ExerciseKind,
    unit: WeightUnit,
): List<String> {
    val weight = unitName(unit).uppercase()
    return when (kind) {
        ExerciseKind.Weight -> listOf(weight, stringResource(R.string.col_reps))
        ExerciseKind.Weighted -> listOf("+$weight", stringResource(R.string.col_reps))
        ExerciseKind.Assisted -> listOf("−$weight", stringResource(R.string.col_reps))
        ExerciseKind.Reps -> listOf(stringResource(R.string.col_reps))
        ExerciseKind.Duration -> listOf(stringResource(R.string.col_time))
        ExerciseKind.Distance -> listOf(stringResource(R.string.col_km), stringResource(R.string.col_time))
    }
}

/** What each input column edits. */
internal enum class Field { Weight, Reps, Time, Distance }

internal fun fields(kind: ExerciseKind): List<Field> =
    when (kind) {
        ExerciseKind.Weight, ExerciseKind.Weighted, ExerciseKind.Assisted -> listOf(Field.Weight, Field.Reps)
        ExerciseKind.Reps -> listOf(Field.Reps)
        ExerciseKind.Duration -> listOf(Field.Time)
        ExerciseKind.Distance -> listOf(Field.Distance, Field.Time)
    }

internal fun Field.text(
    set: WorkSet?,
    unit: WeightUnit,
): String =
    when (this) {
        Field.Weight -> set?.kg?.let { Weights.text(it, unit) }
        Field.Reps -> set?.reps?.toString()
        Field.Time -> set?.seconds?.let { clock(it * 1000L) }
        Field.Distance -> set?.km?.let { Weights.number(it) }
    }.orEmpty()

/** The set with this field set from [text]; empty clears it, and unreadable text leaves it. */
internal fun Field.apply(
    set: WorkSet,
    text: String,
    unit: WeightUnit,
): WorkSet {
    val t = text.trim().replace(',', '.')
    if (t.isEmpty()) {
        return when (this) {
            Field.Weight -> set.copy(kg = null)
            Field.Reps -> set.copy(reps = null)
            Field.Time -> set.copy(seconds = null)
            Field.Distance -> set.copy(km = null)
        }
    }
    return when (this) {
        Field.Weight -> t.toDoubleOrNull()?.let { set.copy(kg = Weights.store(it, unit)) }
        Field.Reps -> t.toIntOrNull()?.let { set.copy(reps = it) }
        Field.Time -> seconds(t)?.let { set.copy(seconds = it) }
        Field.Distance -> t.toDoubleOrNull()?.let { set.copy(km = it) }
    } ?: set
}

/** "90" is 90 s, "1:30" is 90 s, "1:02:00" an hour and two minutes. */
internal fun seconds(text: String): Int? {
    val parts = text.split(':').map { it.toIntOrNull() ?: return null }
    return parts.fold(0) { acc, p -> acc * 60 + p }.takeIf { parts.size <= 3 }
}

@Composable
private fun SetRow(
    exercise: Exercise,
    number: Int,
    position: Int,
    set: WorkSet,
    previous: WorkSet?,
    hint: WorkSet?,
    records: List<Record>,
    unit: WeightUnit,
    onChange: (WorkSet) -> Unit,
    onTick: () -> Unit,
    onRemove: () -> Unit,
) {
    val tone = Tone.Activity.colors()
    val kind = exercise.kind
    var menu by remember { mutableStateOf(false) }
    val name = exercise.name
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (set.done) tone.container else MaterialTheme.colorScheme.surface)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(COLUMN_GAP),
    ) {
        Box {
            // 48 dp to touch, drawn at 40 dp.
            Surface(
                onClick = { menu = true },
                shape = MaterialTheme.shapes.medium,
                color = Color.Transparent,
                modifier = Modifier.size(SET_WIDTH).semanticsLabel(stringResource(R.string.set_options, name, position)),
            ) {
                Box(
                    Modifier.padding(4.dp).background(
                        if (set.done) tone.container else MaterialTheme.colorScheme.surfaceContainerHigh,
                        MaterialTheme.shapes.medium,
                    ),
                    contentAlignment = Alignment.Center,
                ) {
                    val letter = setTypeLetter(set.type)
                    when {
                        records.isNotEmpty() -> {
                            Icon(
                                painterResource(R.drawable.ic_trophy),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary,
                            )
                        }

                        letter != null -> {
                            Text(
                                letter,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color =
                                    if (set.type ==
                                        SetType.Failure
                                    ) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.tertiary
                                    },
                            )
                        }

                        else -> {
                            Text(number.toString(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                SetType.entries.forEach { type ->
                    DropdownMenuItem(
                        text = { Text(setTypeName(type)) },
                        leadingIcon = { Text(setTypeLetter(type) ?: "1", fontWeight = FontWeight.Bold) },
                        onClick = {
                            menu = false
                            onChange(set.copy(type = type))
                        },
                    )
                }
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.remove_set)) },
                    leadingIcon = { Icon(painterResource(DesignR.drawable.ic_delete), contentDescription = null) },
                    onClick = {
                        menu = false
                        onRemove()
                    },
                )
            }
        }
        val previousText = previous?.let { setText(it, kind, unit) }
        Text(
            previousText ?: "—",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier =
                Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .then(
                        if (previous != null) {
                            Modifier
                                .clickable {
                                    onChange(
                                        set.copy(kg = previous.kg, reps = previous.reps, seconds = previous.seconds, km = previous.km),
                                    )
                                }.semanticsLabel(stringResource(R.string.use_previous, name, position, previousText.orEmpty()))
                        } else {
                            Modifier
                        },
                    ).wrapContentHeight(Alignment.CenterVertically),
        )
        fields(kind).forEach { field ->
            SetField(
                value = field.text(set, unit),
                hint = field.text(hint, unit),
                label = fieldLabel(field, name, position),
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
                done = set.done,
            )
        }
        FilledIconToggleButton(
            checked = set.done,
            onCheckedChange = { onTick() },
            colors =
                IconButtonDefaults.filledIconToggleButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    checkedContainerColor = tone.accent,
                    checkedContentColor = MaterialTheme.colorScheme.onPrimary,
                ),
        ) {
            Icon(painterResource(DesignR.drawable.ic_check), stringResource(R.string.set_done, name, position))
        }
    }
}

@Composable
internal fun fieldLabel(
    field: Field,
    name: String,
    position: Int,
): String =
    stringResource(
        when (field) {
            Field.Weight -> R.string.field_weight
            Field.Reps -> R.string.field_reps
            Field.Time -> R.string.field_time
            Field.Distance -> R.string.field_distance
        },
        name,
        position,
    )

/** A set's field: what's typed, or the hint (previous or planned) in grey. */
@Composable
internal fun SetField(
    value: String,
    hint: String,
    label: String,
    keyboard: KeyboardType,
    onValue: (String) -> Unit,
    done: Boolean,
) {
    val state = rememberTextFieldState(value)
    val report by rememberUpdatedState(onValue)
    // A value changed from outside (ticked with the hint, copied from Previous) shows in the field.
    LaunchedEffect(value) {
        if (state.text
                .toString()
                .trim()
                .replace(',', '.') != value
        ) {
            state.setTextAndPlaceCursorAtEnd(value)
        }
    }
    LaunchedEffect(state) { snapshotFlow { state.text.toString() }.drop(1).collect { report(it) } }
    // A table cell, not a form field: an outlined box drawn at 40 dp (TesseraTextField's minimum is
    // 56) inside a 48 dp touch area, so a row is as tight as Hevy's.
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val colors = MaterialTheme.colorScheme
    val style =
        MaterialTheme.typography.bodyLarge.copy(
            textAlign = TextAlign.Center,
            fontWeight = if (done) FontWeight.Bold else FontWeight.Normal,
            color = colors.onSurface,
        )
    BasicTextField(
        state = state,
        textStyle = style,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        lineLimits = TextFieldLineLimits.SingleLine,
        interactionSource = interaction,
        cursorBrush = SolidColor(colors.primary),
        modifier = Modifier.width(FIELD_WIDTH).height(48.dp).semanticsLabel(label),
        decorator = { inner ->
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(vertical = 4.dp)
                    .border(if (focused) 2.dp else 1.dp, if (focused) colors.primary else colors.outline, MaterialTheme.shapes.medium)
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (state.text.isEmpty()) {
                    Text(
                        hint,
                        style = style.copy(color = colors.onSurfaceVariant),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                inner()
            }
        },
    )
}

@Composable
internal fun RecordBanner(
    banner: Banner,
    unit: WeightUnit,
) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        shadowElevation = 6.dp,
        modifier =
            Modifier
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            ExercisePhoto(banner.exercise, size = 48.dp)
            Column(Modifier.padding(start = 12.dp)) {
                Text(banner.exercise.name, style = MaterialTheme.typography.titleMedium)
                banner.records.forEach { record ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(painterResource(R.drawable.ic_trophy), contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(
                            recordText(record, unit),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(start = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RestBar(
    until: Long,
    total: Int,
    now: Long,
    onAdjust: (Int) -> Unit,
    onSkip: () -> Unit,
) {
    val left = (until - now).coerceAtLeast(0)
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, tonalElevation = 3.dp) {
        Column(Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp)) {
            LinearProgressIndicator(
                progress = { if (total > 0) left / (total * 1000f) else 0f },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { onAdjust(-REST_STEP) }) { Text(stringResource(R.string.rest_minus)) }
                Text(
                    clock(left + 999),
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).semanticsLabel(stringResource(R.string.rest_left, clock(left + 999))),
                )
                OutlinedButton(onClick = { onAdjust(REST_STEP) }) { Text(stringResource(R.string.rest_plus)) }
                Spacer(Modifier.width(8.dp))
                Button(onClick = onSkip) { Text(stringResource(R.string.skip)) }
            }
        }
    }
}

private const val REST_STEP = 15

@Composable
internal fun RestDialog(
    current: Int,
    onChoose: (Int) -> Unit,
    onDismiss: () -> Unit,
    title: Int = R.string.rest_timer,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                itemsIndexed(REST_CHOICES) { _, seconds ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .clickable { onChoose(seconds) }
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            restText(seconds),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (seconds == current) FontWeight.Bold else FontWeight.Normal,
                            color = if (seconds == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
