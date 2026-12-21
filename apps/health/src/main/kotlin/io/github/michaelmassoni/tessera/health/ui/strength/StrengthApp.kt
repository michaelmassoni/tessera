package io.github.michaelmassoni.tessera.health.ui.strength

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.michaelmassoni.tessera.core.design.TesseraPageTransition
import io.github.michaelmassoni.tessera.health.R
import io.github.michaelmassoni.tessera.health.engine.WorkoutType
import io.github.michaelmassoni.tessera.health.engine.strength.ActiveSession
import io.github.michaelmassoni.tessera.health.engine.strength.Exercise
import io.github.michaelmassoni.tessera.health.engine.strength.Logging
import io.github.michaelmassoni.tessera.health.engine.strength.Logging.edit
import io.github.michaelmassoni.tessera.health.engine.strength.Logging.finish
import io.github.michaelmassoni.tessera.health.engine.strength.Logging.untickedWithValues
import io.github.michaelmassoni.tessera.health.engine.strength.Routine
import kotlinx.serialization.json.Json
import java.util.UUID

/** The strength screens' routes, under Health's "strength:" key. */
object StrengthRoute {
    const val HOME = "home"
    const val LOG = "log"
    const val SAVE = "save:"
    const val ROUTINE = "routine:"
    const val NEW = "new"
    const val HISTORY = "history"
    const val SESSION = "session:"
    const val EDIT = "edit:"
    const val EXERCISE = "exercise:"
}

private val ActiveSaver =
    Saver<ActiveSession?, String>(
        save = { it?.let { s -> Json.encodeToString(ActiveSession.serializer(), s) } ?: "" },
        restore = { if (it.isEmpty()) null else Json.decodeFromString(ActiveSession.serializer(), it) },
    )

/**
 * The Workout page and everything under it, with their own back stack: Back goes up it and leaves
 * through [onExit] from its first screen.
 */
@Composable
internal fun StrengthApp(
    state: StrengthState,
    actions: StrengthActions,
    onExit: () -> Unit,
    onStartTimed: (WorkoutType) -> Unit,
    modifier: Modifier = Modifier,
    initial: String = StrengthRoute.HOME,
) {
    var stack by rememberSaveable { mutableStateOf(listOf(initial)) }
    // A finished workout being edited, kept apart from the one in progress.
    var editing by rememberSaveable(stateSaver = ActiveSaver) { mutableStateOf<ActiveSession?>(null) }
    var dropping by rememberSaveable { mutableStateOf(0) }
    val route = stack.last()

    fun go(next: String) {
        stack = stack + next
    }

    fun back() {
        if (stack.size > 1) stack = stack.dropLast(1) else onExit()
    }

    fun home() {
        stack = listOf(StrengthRoute.HOME)
    }

    val defaultTitle = stringResource(R.string.workout_default_title)
    val copyName = stringResource(R.string.routine_copy)

    fun create(exercise: Exercise) = actions.update { d -> d.copy(custom = d.custom + exercise) }

    val home =
        object : WorkoutHomeActions {
            override fun startEmpty() {
                actions.start(Logging.empty(UUID.randomUUID().toString(), defaultTitle, actions.now()))
                go(StrengthRoute.LOG)
            }

            override fun startRoutine(routine: Routine) {
                actions.start(Logging.fromRoutine(UUID.randomUUID().toString(), routine, actions.now()))
                go(StrengthRoute.LOG)
            }

            override fun newRoutine() = go(StrengthRoute.ROUTINE + StrengthRoute.NEW)

            override fun editRoutine(id: String) = go(StrengthRoute.ROUTINE + id)

            override fun duplicateRoutine(routine: Routine) =
                actions.update { d ->
                    val i = d.routines.indexOfFirst { it.id == routine.id }
                    val copy = routine.copy(id = UUID.randomUUID().toString(), name = copyName.format(routine.name))
                    d.copy(routines = d.routines.toMutableList().apply { add(i + 1, copy) })
                }

            override fun deleteRoutine(id: String) = actions.update { d -> d.copy(routines = d.routines.filter { it.id != id }) }

            override fun startTimed(type: WorkoutType) = onStartTimed(type)

            override fun resume() = go(StrengthRoute.LOG)

            override fun discardActive() = actions.update { it.copy(active = null) }

            override fun history() = go(StrengthRoute.HISTORY)
        }

    TesseraPageTransition(
        stack,
        depth = { it.size },
        modifier = modifier,
        onBack = if (stack.size > 1) ::back else null,
        contentKey = { it.last() },
        label = "strength",
    ) { pages ->
        val current = pages.last()
        when {
            current == StrengthRoute.HOME -> {
                WorkoutHome(state = state, onBack = ::back, actions = home)
            }

            current == StrengthRoute.LOG -> {
                val active = state.data.active
                if (active == null) {
                    // Gone after Finish or Discard elsewhere (a second window).
                    LaunchedEffect(Unit) { home() }
                } else {
                    LogWorkout(
                        session = active,
                        state = state,
                        onChange = { next -> actions.update { it.copy(active = next) } },
                        onBack = ::back,
                        onFinish = {
                            val unticked = active.untickedWithValues()
                            if (unticked > 0) dropping = unticked else go(StrengthRoute.SAVE + actions.now())
                        },
                        onDiscard = {
                            actions.update { it.copy(active = null) }
                            home()
                        },
                        onOpenExercise = { go(StrengthRoute.EXERCISE + it) },
                        onCreateExercise = ::create,
                        now = actions::now,
                    )
                }
            }

            current.startsWith(StrengthRoute.SAVE) -> {
                val active = state.data.active
                if (active == null) {
                    LaunchedEffect(Unit) { home() }
                } else {
                    SaveWorkout(
                        session = active,
                        end = current.removePrefix(StrengthRoute.SAVE).toLongOrNull() ?: actions.now(),
                        state = state,
                        onBack = ::back,
                        onSave = { session, routine ->
                            actions.save(session, routine)
                            home()
                        },
                        onDiscard = {
                            actions.update { it.copy(active = null) }
                            home()
                        },
                    )
                }
            }

            current.startsWith(StrengthRoute.ROUTINE) -> {
                val id = current.removePrefix(StrengthRoute.ROUTINE)
                val existing = state.data.routines.firstOrNull { it.id == id }
                RoutineEditor(
                    initial = existing ?: Routine(id = UUID.randomUUID().toString(), name = ""),
                    isNew = existing == null,
                    state = state,
                    onBack = ::back,
                    onSave = { routine ->
                        actions.update { d ->
                            val known = d.routines.any { it.id == routine.id }
                            d.copy(
                                routines =
                                    if (known) {
                                        d.routines.map {
                                            if (it.id ==
                                                routine.id
                                            ) {
                                                routine
                                            } else {
                                                it
                                            }
                                        }
                                    } else {
                                        d.routines + routine
                                    },
                            )
                        }
                        back()
                    },
                    onCreateExercise = ::create,
                )
            }

            current == StrengthRoute.HISTORY -> {
                HistoryScreen(state = state, onBack = ::back, onOpen = { go(StrengthRoute.SESSION + it) })
            }

            current.startsWith(StrengthRoute.SESSION) -> {
                val session = state.data.sessions.firstOrNull { it.id == current.removePrefix(StrengthRoute.SESSION) }
                if (session == null) {
                    LaunchedEffect(Unit) { back() }
                } else {
                    SessionScreen(
                        session = session,
                        state = state,
                        onBack = ::back,
                        onEdit = {
                            editing = session.edit()
                            go(StrengthRoute.EDIT + session.id)
                        },
                        onDelete = {
                            actions.delete(session)
                            back()
                        },
                        onOpenExercise = { go(StrengthRoute.EXERCISE + it) },
                    )
                }
            }

            current.startsWith(StrengthRoute.EDIT) -> {
                val original = state.data.sessions.firstOrNull { it.id == current.removePrefix(StrengthRoute.EDIT) }
                val draft = editing
                if (original == null || draft == null) {
                    LaunchedEffect(Unit) { back() }
                } else {
                    LogWorkout(
                        session = draft,
                        state = state,
                        onChange = { editing = it },
                        onBack = ::back,
                        onFinish = {
                            actions.update { d ->
                                val saved = draft.finish(end = original.end, note = original.note)
                                d.copy(sessions = d.sessions.map { if (it.id == original.id) saved else it })
                            }
                            editing = null
                            back()
                        },
                        onDiscard = ::back,
                        onOpenExercise = { go(StrengthRoute.EXERCISE + it) },
                        onCreateExercise = ::create,
                        editing = true,
                    )
                }
            }

            current.startsWith(StrengthRoute.EXERCISE) -> {
                val exercise = state.library.of(current.removePrefix(StrengthRoute.EXERCISE))
                ExercisePage(
                    exercise = exercise,
                    state = state,
                    onBack = ::back,
                    onRename = { name ->
                        actions.update { d ->
                            if (exercise.custom) {
                                d.copy(custom = d.custom.map { if (it.id == exercise.id) it.copy(name = name) else it })
                            } else {
                                d.copy(names = d.names + (exercise.id to name))
                            }
                        }
                    },
                    onOpenSession = { go(StrengthRoute.SESSION + it) },
                )
            }
        }
    }

    if (dropping > 0) {
        AlertDialog(
            onDismissRequest = { dropping = 0 },
            title = { Text(stringResource(R.string.unticked_title)) },
            text = { Text(pluralStringResource(R.plurals.unticked_text, dropping, dropping)) },
            confirmButton = {
                TextButton(onClick = {
                    dropping = 0
                    go(StrengthRoute.SAVE + actions.now())
                }) { Text(stringResource(R.string.finish_anyway)) }
            },
            dismissButton = { TextButton(onClick = { dropping = 0 }) { Text(stringResource(R.string.keep_logging)) } },
        )
    }
}
