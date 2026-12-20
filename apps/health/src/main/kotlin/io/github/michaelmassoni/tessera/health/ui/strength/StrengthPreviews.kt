package io.github.michaelmassoni.tessera.health.ui.strength

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import io.github.michaelmassoni.tessera.core.design.TesseraPreviews
import io.github.michaelmassoni.tessera.core.design.TesseraTheme
import io.github.michaelmassoni.tessera.health.engine.strength.ActiveSession
import io.github.michaelmassoni.tessera.health.engine.strength.ExerciseEntry
import io.github.michaelmassoni.tessera.health.engine.strength.Library
import io.github.michaelmassoni.tessera.health.engine.strength.Record
import io.github.michaelmassoni.tessera.health.engine.strength.RecordType
import io.github.michaelmassoni.tessera.health.engine.strength.Routine
import io.github.michaelmassoni.tessera.health.engine.strength.Session
import io.github.michaelmassoni.tessera.health.engine.strength.SetType
import io.github.michaelmassoni.tessera.health.engine.strength.StrengthData
import io.github.michaelmassoni.tessera.health.engine.strength.WorkSet
import java.time.LocalDate
import java.time.ZoneId

/** Strength actions that do nothing, for previews. */
internal object NoStrength : StrengthActions {
    override fun update(change: (StrengthData) -> StrengthData) = Unit

    override fun start(session: ActiveSession) = Unit

    override fun save(
        session: Session,
        routine: Routine?,
    ) = Unit

    override fun delete(session: Session) = Unit

    override fun now(): Long = PREVIEW_NOW
}

private val DAY = LocalDate.of(2026, 12, 15)

/** The previews' clock: a fixed time, so screenshots don't change. */
internal val PREVIEW_NOW =
    DAY
        .atTime(13, 20)
        .atZone(ZoneId.systemDefault())
        .toInstant()
        .toEpochMilli()
private const val MIN = 60_000L
private const val BENCH = "Barbell_Bench_Press_-_Medium_Grip"
private const val PRESS = "Dumbbell_Shoulder_Press"
private const val RAISE = "Side_Lateral_Raise"
private const val PULL = "Band_Assisted_Pull-Up"
private const val ROW = "Bent_Over_Barbell_Row"

private fun done(
    kg: Double,
    reps: Int,
    type: SetType = SetType.Normal,
) = WorkSet(type = type, kg = kg, reps = reps, done = true)

private fun pushDay(
    start: Long,
    bench: Double,
) = Session(
    id = "push-$start",
    title = "Push day",
    start = start,
    end = start + 68 * MIN,
    exercises =
        listOf(
            ExerciseEntry(BENCH, listOf(done(20.0, 10, SetType.Warmup), done(bench, 12), done(bench, 12), done(bench, 10))),
            ExerciseEntry(PRESS, listOf(done(14.0, 10), done(14.0, 10), done(14.0, 9))),
            ExerciseEntry(RAISE, listOf(done(8.0, 15), done(8.0, 14))),
        ),
)

private val routines =
    listOf(
        Routine(
            "pull",
            "Pull day",
            listOf(
                ExerciseEntry(PULL, List(3) { WorkSet() }, restSeconds = 90, note = "2 grey bands"),
                ExerciseEntry(ROW, List(3) { WorkSet() }, restSeconds = 120),
            ),
        ),
        Routine(
            "push",
            "Push day",
            listOf(
                ExerciseEntry(BENCH, listOf(WorkSet(type = SetType.Warmup)) + List(3) { WorkSet(kg = 50.0, reps = 12) }, restSeconds = 120),
                ExerciseEntry(PRESS, List(3) { WorkSet() }, restSeconds = 90, superset = 1),
                ExerciseEntry(RAISE, List(2) { WorkSet() }, restSeconds = 60, superset = 1),
            ),
        ),
    )

private val history = listOf(pushDay(PREVIEW_NOW - 5 * 24 * 60 * MIN, 50.0), pushDay(PREVIEW_NOW - 12 * 24 * 60 * MIN, 47.5))

private val active =
    ActiveSession(
        id = "now",
        title = "Push day",
        start = PREVIEW_NOW - 21 * MIN,
        routineId = "push",
        exercises =
            listOf(
                ExerciseEntry(
                    BENCH,
                    listOf(done(20.0, 10, SetType.Warmup), done(60.0, 12), WorkSet(kg = 55.0), WorkSet()),
                    restSeconds = 120,
                    note = "Pause at the bottom",
                ),
                ExerciseEntry(PRESS, List(3) { WorkSet() }, restSeconds = 90, superset = 1),
                ExerciseEntry(RAISE, List(3) { WorkSet() }, restSeconds = 60, superset = 1),
            ),
        restUntil = PREVIEW_NOW + 75_000,
        restTotal = 120,
    )

@Composable
private fun sample(data: StrengthData = StrengthData(routines = routines, sessions = history)): StrengthState {
    val context = LocalContext.current
    val builtIn = remember { context.assets.open("exercises.json").use { Library.parse(it.reader().readText()) } }
    return StrengthState(data, Library(builtIn, names = mapOf(BENCH to "Bench Press (Barbell)", PULL to "Pull Up (Assisted)")))
}

@Composable
private fun Screen(content: @Composable () -> Unit) {
    TesseraTheme(dynamicColor = false) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) { content() }
    }
}

@TesseraPreviews
@Composable
private fun WorkoutHomePreview() =
    Screen {
        WorkoutHome(sample(), onBack = {}, actions = PreviewHomeActions)
    }

@TesseraPreviews
@Composable
private fun LogWorkoutPreview() =
    Screen {
        LogWorkout(
            session = active,
            state = sample(),
            onChange = {},
            onBack = {},
            onFinish = {},
            onDiscard = {},
            onOpenExercise = {},
            onCreateExercise = {},
            now = { PREVIEW_NOW },
        )
    }

@Preview
@Composable
private fun LogEmptyPreview() =
    Screen {
        LogWorkout(
            session = ActiveSession("empty", "Workout", PREVIEW_NOW - 206_000),
            state = sample(),
            onChange = {},
            onBack = {},
            onFinish = {},
            onDiscard = {},
            onOpenExercise = {},
            onCreateExercise = {},
            now = { PREVIEW_NOW },
        )
    }

@Preview
@Composable
private fun RecordBannerPreview() =
    Screen {
        val state = sample()
        Column {
            RecordBanner(
                Banner(state.library.of(BENCH), listOf(Record(RecordType.HeaviestWeight, 60.0), Record(RecordType.OneRepMax, 84.0)), "0:1"),
                state.unit,
            )
        }
    }

@TesseraPreviews
@Composable
private fun SaveWorkoutPreview() =
    Screen {
        SaveWorkout(session = active, end = PREVIEW_NOW, state = sample(), onBack = {}, onSave = { _, _ -> }, onDiscard = {})
    }

@TesseraPreviews
@Composable
private fun RoutineEditorPreview() =
    Screen {
        RoutineEditor(initial = routines[1], isNew = false, state = sample(), onBack = {}, onSave = {}, onCreateExercise = {})
    }

@TesseraPreviews
@Composable
private fun ExercisePickerPreview() =
    Screen {
        ExercisePicker(sample(), multiple = true, onAdd = {}, onCreate = {}, onBack = {})
    }

@TesseraPreviews
@Composable
private fun HistoryPreview() =
    Screen {
        HistoryScreen(sample(), onBack = {}, onOpen = {})
    }

@TesseraPreviews
@Composable
private fun SessionPreview() =
    Screen {
        SessionScreen(history[0], sample(), onBack = {}, onEdit = {}, onDelete = {}, onOpenExercise = {})
    }

@TesseraPreviews
@Composable
private fun ExercisePagePreview() =
    Screen {
        val state = sample()
        ExercisePage(state.library.of(BENCH), state, onBack = {}, onRename = {}, onOpenSession = {}, today = DAY)
    }

private object PreviewHomeActions : WorkoutHomeActions {
    override fun startEmpty() = Unit

    override fun startRoutine(routine: Routine) = Unit

    override fun newRoutine() = Unit

    override fun editRoutine(id: String) = Unit

    override fun duplicateRoutine(routine: Routine) = Unit

    override fun deleteRoutine(id: String) = Unit

    override fun startTimed(type: io.github.michaelmassoni.tessera.health.engine.WorkoutType) = Unit

    override fun resume() = Unit

    override fun discardActive() = Unit

    override fun history() = Unit
}
