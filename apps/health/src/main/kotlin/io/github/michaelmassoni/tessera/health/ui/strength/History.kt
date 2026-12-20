package io.github.michaelmassoni.tessera.health.ui.strength

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.core.design.TesseraTextField
import io.github.michaelmassoni.tessera.health.R
import io.github.michaelmassoni.tessera.health.engine.Bucket
import io.github.michaelmassoni.tessera.health.engine.WeightUnit
import io.github.michaelmassoni.tessera.health.engine.strength.Exercise
import io.github.michaelmassoni.tessera.health.engine.strength.ExerciseEntry
import io.github.michaelmassoni.tessera.health.engine.strength.Record
import io.github.michaelmassoni.tessera.health.engine.strength.RecordType
import io.github.michaelmassoni.tessera.health.engine.strength.Records
import io.github.michaelmassoni.tessera.health.engine.strength.Session
import io.github.michaelmassoni.tessera.health.engine.strength.SetType
import io.github.michaelmassoni.tessera.health.engine.strength.Supersets
import io.github.michaelmassoni.tessera.health.engine.strength.Weights
import io.github.michaelmassoni.tessera.health.ui.Chart
import io.github.michaelmassoni.tessera.health.ui.ChartStyle
import io.github.michaelmassoni.tessera.health.ui.Tone
import io.github.michaelmassoni.tessera.health.ui.colors
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import io.github.michaelmassoni.tessera.core.design.R as DesignR

private fun date(
    millis: Long,
    style: FormatStyle = FormatStyle.MEDIUM,
): String =
    Instant
        .ofEpochMilli(
            millis,
        ).atZone(ZoneId.systemDefault())
        .toLocalDateTime()
        .format(DateTimeFormatter.ofLocalizedDateTime(style, FormatStyle.SHORT))

private fun day(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()

/** The history: finished workouts, newest first (docs/health.md, History). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HistoryScreen(
    state: StrengthState,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.history)) },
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
                if (state.data.sessions.isEmpty()) {
                    item {
                        Text(
                            stringResource(R.string.no_history),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 24.dp),
                        )
                    }
                }
                items(state.data.sessions, key = { it.id }) { session ->
                    SessionCard(session, state) { onOpen(session.id) }
                }
            }
        }
    }
}

@Composable
private fun SessionCard(
    session: Session,
    state: StrengthState,
    onOpen: () -> Unit,
) {
    Card(
        onClick = onOpen,
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(20.dp)) {
            Text(session.title, style = MaterialTheme.typography.titleLarge)
            Text(date(session.start), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.padding(vertical = 12.dp)) {
                Stat(stringResource(R.string.duration), durationText(session.end - session.start), Modifier.weight(1f))
                Stat(
                    stringResource(R.string.volume),
                    weightText(Records.volume(session.exercises, state.library), state.unit),
                    Modifier.weight(1f),
                )
                Stat(stringResource(R.string.sets), session.exercises.sumOf { it.sets.size }.toString(), Modifier.weight(1f))
            }
            session.exercises.forEach { e ->
                val exercise = state.library.of(e.exerciseId)
                Text(
                    stringResource(R.string.exercise_summary, e.sets.size, exercise.name),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** One finished workout: every set, with Edit and Delete. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SessionScreen(
    session: Session,
    state: StrengthState,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onOpenExercise: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val history = state.data.sessions.filter { it.start < session.start }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(session.title) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(DesignR.drawable.ic_arrow_back), stringResource(R.string.back))
                    }
                },
                actions = {
                    Box {
                        IconButton(onClick = { menu = true }) {
                            Icon(painterResource(DesignR.drawable.ic_more_vert), stringResource(R.string.more_options))
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.edit)) }, onClick = {
                                menu = false
                                onEdit()
                            })
                            DropdownMenuItem(text = { Text(stringResource(R.string.delete)) }, onClick = {
                                menu = false
                                deleting = true
                            })
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                Modifier.widthIn(max = 640.dp).fillMaxWidth(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            ) {
                item {
                    Text(
                        date(session.start, FormatStyle.FULL),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(Modifier.padding(vertical = 12.dp)) {
                        Stat(stringResource(R.string.duration), durationText(session.end - session.start), Modifier.weight(1f))
                        Stat(
                            stringResource(R.string.volume),
                            weightText(Records.volume(session.exercises, state.library), state.unit),
                            Modifier.weight(1f),
                        )
                        Stat(stringResource(R.string.sets), session.exercises.sumOf { it.sets.size }.toString(), Modifier.weight(1f))
                    }
                    if (session.note.isNotBlank()) {
                        Text(
                            session.note,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(bottom = 12.dp),
                        )
                    }
                    HorizontalDivider()
                }
                val numbers = Supersets.numbers(session.exercises)
                items(session.exercises.withIndex().toList(), key = { it.index }) { (_, entry) ->
                    val exercise = state.library.of(entry.exerciseId)
                    val kind = exercise.kind
                    val live = Records.live(Records.bests(history, entry.exerciseId, kind), entry.sets, kind)
                    EntrySets(entry, exercise, live, state.unit, entry.superset?.let { numbers[it] }) { onOpenExercise(entry.exerciseId) }
                }
            }
        }
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(stringResource(R.string.delete_workout_title)) },
            text = { Text(stringResource(R.string.delete_workout_text)) },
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

/** An exercise's sets in a finished workout, a trophy by each that set a record. */
@Composable
private fun EntrySets(
    entry: ExerciseEntry,
    exercise: Exercise,
    records: List<List<Record>>,
    unit: WeightUnit,
    superset: Int?,
    onOpen: () -> Unit,
) {
    Column(Modifier.padding(vertical = 12.dp)) {
        Row(
            Modifier.fillMaxWidth().clickableRow(onOpen).padding(vertical = 4.dp),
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
        if (superset != null) SupersetLabel(superset, Modifier.padding(bottom = 4.dp))
        if (entry.workoutNote.isNotBlank()) {
            Text(entry.workoutNote, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 4.dp))
        }
        var working = 0
        entry.sets.forEachIndexed { j, set ->
            val number = if (set.type == SetType.Warmup) 0 else ++working
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    setTypeLetter(set.type) ?: number.toString(),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (set.type == SetType.Normal) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.width(40.dp),
                )
                Text(setText(set, exercise.kind, unit), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                val broken = records.getOrNull(j).orEmpty()
                if (broken.isNotEmpty()) {
                    val names = broken.map { recordName(it.type) }.joinToString()
                    Icon(
                        painterResource(R.drawable.ic_trophy),
                        contentDescription = names,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

private enum class Range(
    val days: Long?,
) {
    Quarter(91),
    Year(366),
    All(null),
}

/** An exercise's page: charts, records, set records and its history (docs/health.md, Exercise page). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExercisePage(
    exercise: Exercise,
    state: StrengthState,
    onBack: () -> Unit,
    onRename: ((String) -> Unit)?,
    onOpenSession: (String) -> Unit,
    modifier: Modifier = Modifier,
    today: LocalDate = LocalDate.now(),
) {
    val sessions = state.data.sessions
    val types = Records.types(exercise.kind)
    var type by rememberSaveable { mutableStateOf(types.first()) }
    var range by rememberSaveable { mutableStateOf(Range.Quarter) }
    var menu by remember { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    val bests = remember(sessions, exercise) { Records.bests(sessions, exercise.id, exercise.kind) }
    val setRecords = remember(sessions, exercise) { if (exercise.kind.weight) Records.setRecords(sessions, exercise.id) else emptyList() }
    val points = remember(sessions, exercise, type) { Records.perSession(sessions, exercise.id, type) }
    val shown = points.filter { (start, _) -> range.days?.let { day(start) >= today.minusDays(it) } ?: true }
    val worked = sessions.filter { s -> s.exercises.any { it.exerciseId == exercise.id } }
    val unit = state.unit

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(exercise.name) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(DesignR.drawable.ic_arrow_back), stringResource(R.string.back))
                    }
                },
                actions = {
                    if (onRename != null) {
                        Box {
                            IconButton(onClick = { menu = true }) {
                                Icon(painterResource(DesignR.drawable.ic_more_vert), stringResource(R.string.more_options))
                            }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text(stringResource(R.string.rename)) }, onClick = {
                                    menu = false
                                    renaming = true
                                })
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                Modifier.widthIn(max = 640.dp).fillMaxWidth(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            ) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ExercisePhoto(exercise, size = 72.dp)
                        Column(Modifier.padding(start = 16.dp)) {
                            Text(
                                listOf(equipmentName(exercise.equipment), kindName(exercise.kind)).joinToString(" · "),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            if (exercise.primary.isNotEmpty()) {
                                Text(
                                    stringResource(R.string.primary_muscles, exercise.primary.map { muscleName(it) }.joinToString(", ")),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (exercise.secondary.isNotEmpty()) {
                                Text(
                                    stringResource(
                                        R.string.secondary_muscles,
                                        exercise.secondary.map { muscleName(it) }.joinToString(", "),
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                if (worked.isEmpty()) {
                    item {
                        Text(
                            stringResource(R.string.exercise_not_done),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 24.dp),
                        )
                    }
                } else {
                    item {
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()).padding(top = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            types.forEach { t -> FilterChip(selected = t == type, onClick = { type = t }, label = { Text(recordName(t)) }) }
                        }
                        val color = Tone.Activity.colors().accent
                        val description =
                            shown
                                .lastOrNull()
                                ?.let { (_, v) ->
                                    stringResource(R.string.chart_latest, recordName(type), recordValue(Record(type, v), unit))
                                }.orEmpty()
                        Chart(
                            buckets = shown.map { (start, v) -> Bucket(day(start), chartValue(type, v, unit)) },
                            style = ChartStyle.Line,
                            description = description,
                            color = color,
                            tick = { Weights.number(it) },
                            labels =
                                if (shown.isEmpty()) {
                                    emptyMap()
                                } else {
                                    mapOf(0 to shortDate(shown.first().first), shown.lastIndex to shortDate(shown.last().first))
                                },
                            modifier = Modifier.fillMaxWidth().height(200.dp).padding(vertical = 12.dp),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Range.entries.forEach { r ->
                                FilterChip(
                                    selected = r == range,
                                    onClick = { range = r },
                                    label = {
                                        Text(
                                            stringResource(
                                                when (r) {
                                                    Range.Quarter -> R.string.range_3m
                                                    Range.Year -> R.string.range_year
                                                    Range.All -> R.string.range_all
                                                },
                                            ),
                                        )
                                    },
                                )
                            }
                        }
                    }
                    item {
                        Heading(stringResource(R.string.personal_records))
                        types.forEach { t ->
                            bests[t]?.let { v ->
                                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                                    Text(recordName(t), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                                    Text(
                                        recordValue(Record(t, v), unit),
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }
                        }
                    }
                    if (setRecords.isNotEmpty()) {
                        item {
                            Heading(stringResource(R.string.set_records))
                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                Text(
                                    stringResource(R.string.col_reps),
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(stringResource(R.string.best_weight), style = MaterialTheme.typography.labelMedium)
                            }
                            setRecords.forEach { (reps, kg) ->
                                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                    Text(reps.toString(), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                                    Text(weightText(kg, unit), style = MaterialTheme.typography.bodyLarge)
                                }
                            }
                        }
                    }
                    item { Heading(stringResource(R.string.history)) }
                    items(worked, key = { it.id }) { s ->
                        Column(Modifier.fillMaxWidth().clickableRow { onOpenSession(s.id) }.padding(vertical = 8.dp)) {
                            Text(s.title, style = MaterialTheme.typography.titleSmall)
                            Text(
                                date(s.start),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            s.exercises.filter { it.exerciseId == exercise.id }.flatMap { it.sets }.forEach { set ->
                                Text(
                                    listOfNotNull(setTypeLetter(set.type), setText(set, exercise.kind, unit)).joinToString("  "),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    if (renaming && onRename != null) {
        var name by rememberSaveable { mutableStateOf(exercise.name) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text(stringResource(R.string.rename_exercise)) },
            text = {
                TesseraTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.exercise_name)) },
                )
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    renaming = false
                    onRename(name.trim())
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** The chart's number for [value]: weights in the user's unit, times in minutes, the rest as they are. */
private fun chartValue(
    type: RecordType,
    value: Double,
    unit: WeightUnit,
): Double =
    when (type) {
        RecordType.HeaviestWeight, RecordType.OneRepMax, RecordType.SetVolume, RecordType.SessionVolume -> Weights.show(value, unit)
        RecordType.LongestTime, RecordType.BestPace -> value / 60
        else -> value
    }

private fun shortDate(millis: Long): String = day(millis).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT))

@Composable
private fun Heading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(top = 24.dp, bottom = 4.dp).semantics { heading() },
    )
}
