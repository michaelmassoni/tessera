package io.github.michaelmassoni.tessera.health.ui.strength

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.mutableLongStateOf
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
import io.github.michaelmassoni.tessera.health.engine.strength.ActiveSession
import io.github.michaelmassoni.tessera.health.engine.strength.Logging.doneSets
import io.github.michaelmassoni.tessera.health.engine.strength.Logging.finish
import io.github.michaelmassoni.tessera.health.engine.strength.Record
import io.github.michaelmassoni.tessera.health.engine.strength.Records
import io.github.michaelmassoni.tessera.health.engine.strength.Routine
import io.github.michaelmassoni.tessera.health.engine.strength.Routines
import io.github.michaelmassoni.tessera.health.engine.strength.Session
import io.github.michaelmassoni.tessera.health.ui.DateTimeRow
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** Every record [session] broke, by exercise id, against the history before it. */
internal fun recordsOf(
    session: ActiveSession,
    state: StrengthState,
): List<Pair<String, List<Record>>> {
    val history = state.data.sessions.filter { it.id != session.id && it.start < session.start }
    return session.exercises.mapNotNull { e ->
        val kind = state.library.of(e.exerciseId).kind
        val broken = Records.broken(Records.bests(history, e.exerciseId, kind), e.sets.filter { it.done }, kind)
        if (broken.isEmpty()) null else e.exerciseId to broken
    }
}

/**
 * Save workout (docs/health.md, Finish): title, note, the numbers and records, when it was. Saving
 * asks to update the routine it came from when its exercises or sets changed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SaveWorkout(
    session: ActiveSession,
    end: Long,
    state: StrengthState,
    onBack: () -> Unit,
    onSave: (Session, Routine?) -> Unit,
    onDiscard: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var title by rememberSaveable { mutableStateOf(session.title) }
    var note by rememberSaveable { mutableStateOf("") }
    var start by rememberSaveable { mutableLongStateOf(session.start) }
    var finish by rememberSaveable { mutableLongStateOf(end) }
    var asking by rememberSaveable { mutableStateOf(false) }
    var discarding by rememberSaveable { mutableStateOf(false) }
    val records = remember(session, state.data.sessions) { recordsOf(session, state) }
    val routine = state.data.routines.firstOrNull { it.id == session.routineId }

    fun done(): Session = session.finish(end = finish, title = title, note = note, start = start)

    fun save() {
        val result = done()
        if (routine != null && Routines.changed(routine, session)) asking = true else onSave(result, null)
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.save_workout)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(DesignR.drawable.ic_arrow_back), stringResource(R.string.back))
                    }
                },
                actions = {
                    Button(onClick = ::save, enabled = session.doneSets() > 0, modifier = Modifier.padding(end = 8.dp)) {
                        Text(stringResource(R.string.save))
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).imePadding(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                TesseraTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(stringResource(R.string.workout_name)) },
                    textStyle = MaterialTheme.typography.titleLarge,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                TesseraTextField(
                    value = note,
                    onValueChange = { note = it },
                    placeholder = { Text(stringResource(R.string.how_did_it_go)) },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row {
                    Stat(stringResource(R.string.duration), durationText(finish - start), Modifier.weight(1f), highlight = true)
                    Stat(
                        stringResource(R.string.volume),
                        weightText(Records.volume(session.exercises, state.library), state.unit),
                        Modifier.weight(1f),
                    )
                    Stat(stringResource(R.string.sets), session.doneSets().toString(), Modifier.weight(1f))
                }
                if (session.doneSets() == 0) {
                    Text(
                        stringResource(R.string.no_sets_ticked),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (records.isNotEmpty()) {
                    HorizontalDivider()
                    Text(
                        stringResource(R.string.records_this_workout),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() },
                    )
                    records.forEach { (id, broken) ->
                        val exercise = state.library.of(id)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ExercisePhoto(exercise, size = 40.dp)
                            Column(Modifier.padding(start = 12.dp)) {
                                Text(exercise.name, style = MaterialTheme.typography.titleSmall)
                                broken.forEach { record ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            painterResource(R.drawable.ic_trophy),
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.tertiary,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            recordText(record, state.unit),
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.padding(start = 6.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                HorizontalDivider()
                DateTimeRow(stringResource(R.string.started), start) { start = it.coerceAtMost(finish) }
                DateTimeRow(stringResource(R.string.ended), finish) { finish = it.coerceAtLeast(start) }
                TextButton(onClick = { discarding = true }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                    Text(stringResource(R.string.discard_workout_button), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    if (asking && routine != null) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(stringResource(R.string.update_routine_title, routine.name)) },
            text = { Text(stringResource(R.string.update_routine_text)) },
            confirmButton = {
                TextButton(onClick = {
                    asking = false
                    val result = done()
                    onSave(result, Routines.updated(routine, session))
                }) { Text(stringResource(R.string.update_routine)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    asking = false
                    onSave(done(), null)
                }) { Text(stringResource(R.string.keep_routine)) }
            },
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
