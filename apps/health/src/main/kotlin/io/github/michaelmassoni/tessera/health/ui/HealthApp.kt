package io.github.michaelmassoni.tessera.health.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.github.michaelmassoni.tessera.core.design.TesseraPageTransition
import io.github.michaelmassoni.tessera.health.data.Entry
import io.github.michaelmassoni.tessera.health.engine.CustomEntry
import io.github.michaelmassoni.tessera.health.engine.CustomType
import io.github.michaelmassoni.tessera.health.engine.Dashboard
import io.github.michaelmassoni.tessera.health.engine.DoseKey
import io.github.michaelmassoni.tessera.health.engine.DoseStatus
import io.github.michaelmassoni.tessera.health.engine.DoseUnit
import io.github.michaelmassoni.tessera.health.engine.Habit
import io.github.michaelmassoni.tessera.health.engine.HealthData
import io.github.michaelmassoni.tessera.health.engine.Medication
import io.github.michaelmassoni.tessera.health.engine.MedicationData
import io.github.michaelmassoni.tessera.health.engine.Metric
import io.github.michaelmassoni.tessera.health.engine.Prefs
import io.github.michaelmassoni.tessera.health.engine.Reading
import io.github.michaelmassoni.tessera.health.engine.Recaps
import io.github.michaelmassoni.tessera.health.engine.Series
import io.github.michaelmassoni.tessera.health.engine.Units
import io.github.michaelmassoni.tessera.health.engine.WorkoutType
import io.github.michaelmassoni.tessera.health.reminders.CriticalProblem
import io.github.michaelmassoni.tessera.health.ui.strength.StrengthActions
import io.github.michaelmassoni.tessera.health.ui.strength.StrengthApp
import io.github.michaelmassoni.tessera.health.ui.strength.StrengthRoute
import io.github.michaelmassoni.tessera.health.ui.strength.StrengthState
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Health Connect, as far as Today is concerned. */
enum class ConnectState {
    /** Being checked. */
    Loading,

    /** Connected: at least one metric can be read. */
    Ready,

    /** Health Connect is there but Health may read nothing yet. */
    NeedsPermission,

    /** Android 12 or 13 without the Health Connect app. */
    NeedsInstall,

    /** No Health Connect on this phone: habits and custom measurements only. */
    Unavailable,
}

/** Everything the screens show. */
data class HealthState(
    val today: LocalDate,
    val data: HealthData,
    val units: Units,
    val connect: ConnectState,
    /** The metrics Health may read, and their series once loaded. */
    val readable: Set<Metric> = emptySet(),
    val series: Map<Metric, Series> = emptyMap(),
    /** Offer to count steps with the phone (not decided yet, and the phone has a step counter). */
    val offerSteps: Boolean = false,
    /** Strength workouts: routines, history and the one in progress. */
    val strength: StrengthState = StrengthState(),
    /** The walk, run, ride or hike in progress: its route so far (docs/health.md, Routes). */
    val route: RouteView = RouteView(),
    /** Finish is writing the workout to Health Connect. */
    val finishing: Boolean = false,
    /** Medications and their answered doses. */
    val medications: MedicationData = MedicationData(),
    /** The time, for which doses are on the list: kept to the last time Health was opened or the day changed. */
    val time: LocalTime = LocalTime.NOON,
    /** What stops Critical reminders from coming loudly and on time, if anything. */
    val critical: CriticalProblem? = null,
) {
    fun series(metric: Metric): Series = series[metric] ?: Series.Empty
}

/** A workout Finish has dealt with: its id in Health Connect, to show its summary, or null to go back to Today. */
data class Finished(
    val id: String?,
)

/** What the screens ask for. */
interface HealthActions : WorkoutDetailSource {
    /** Asks for Health Connect's permissions, or opens its install page. */
    fun connect()

    fun save(entry: Entry)

    fun delete(
        metric: Metric,
        clientId: String,
    )

    fun saveCustom(entry: CustomEntry)

    fun deleteCustom(id: String)

    fun saveCustomType(type: CustomType)

    fun checkIn(
        habitId: String,
        date: LocalDate,
        delta: Int,
    )

    fun saveHabit(habit: Habit)

    fun deleteHabit(id: String)

    /** Saves a medication; with [fillEarlier], marks the doses from before it was added as taken. */
    fun saveMedication(
        medication: Medication,
        fillEarlier: Boolean,
    )

    fun stopMedication(medication: Medication)

    fun deleteMedication(id: String)

    /** Opens the setting behind [HealthState.critical]. */
    fun fixCritical()

    /** Sets the answer to doses, or clears it with a null [status]. */
    fun answerDoses(
        keys: List<DoseKey>,
        status: DoseStatus?,
    )

    /** Records a dose of an as-needed medication: now, or at an earlier [at]. */
    fun takeNeeded(
        id: String,
        at: LocalDateTime? = null,
    )

    /** Sets what's left of a medication, or with null stops keeping track. */
    fun setStock(
        id: String,
        amount: Double?,
        unit: DoseUnit,
    )

    fun refill(
        id: String,
        amount: Double,
    )

    /** Turns counting steps with the phone on or off (asking for physical activity when on). */
    fun countSteps(on: Boolean)

    fun openSettings()

    fun startWorkout(type: WorkoutType)

    fun pauseWorkout()

    fun resumeWorkout()

    /** Writes the workout to Health Connect and clears it (kept if it can't be written), then hands over [Finished]. */
    fun finishWorkout()

    fun discardWorkout()

    /** Asks for location, to map a walk, run, ride or hike. */
    fun allowLocation()

    /** Opens Android's location settings, when location is off. */
    fun locationSettings()

    /** Changes goals or Today's tiles. */
    fun updatePrefs(transform: (Prefs) -> Prefs)

    /** A day of a total as hourly sums (the Day span), read when shown. */
    suspend fun hourly(
        metric: Metric,
        date: LocalDate,
    ): Map<Int, Double>
}

/** What the entry sheet adds or edits: a metric's record or a custom measurement's entry. */
data class EntryTarget(
    val key: String,
    val existing: Reading? = null,
)

// How deep a screen is, for which way it slides: the same levels back() climbs.
internal fun healthDepth(key: String): Int =
    when {
        key == TODAY -> 0
        key.startsWith(EDIT_HABIT) || key.startsWith(EDIT_MEDICATION) -> 3
        key.startsWith(HABIT) || key == NEW_HABIT || key.startsWith(SESSION) || key.startsWith(FINISHED) -> 2
        key.startsWith(MEDICATION) || key == NEW_MEDICATION -> 2
        else -> 1
    }

internal const val TODAY = "today"
internal const val HABITS = "habits"
internal const val NEW_HABIT = "new-habit"
internal const val SERIES = "series:"
internal const val HABIT = "habit:"
internal const val EDIT_HABIT = "edit:"
internal const val MEDICATIONS = "medications"
internal const val NEW_MEDICATION = "new-medication"
internal const val MEDICATION = "medication:"
internal const val EDIT_MEDICATION = "edit-medication:"
internal const val WORKOUT = "workout"
internal const val STRENGTH = "strength:"
internal const val SESSION = "session:"

/** A workout just finished: the same page as [SESSION], but leaving it goes to Today. */
internal const val FINISHED = "finished:"
internal const val RECAP = "recap:"

/**
 * The app: Today, a metric or measurement over time, the habits, a habit and its editor; and the
 * sheet that adds a record. [openHabit] (from a reminder) opens that habit, and [finished] a
 * workout's summary once Finish has saved it.
 */
@Composable
fun HealthApp(
    state: HealthState,
    actions: HealthActions,
    strength: StrengthActions,
    snackbar: SnackbarHostState,
    modifier: Modifier = Modifier,
    openHabit: String? = null,
    onOpenHabitSeen: () -> Unit = {},
    openMedications: Boolean = false,
    onOpenMedicationsSeen: () -> Unit = {},
    openWorkout: Boolean = false,
    onOpenWorkoutSeen: () -> Unit = {},
    openRecap: LocalDate? = null,
    onOpenRecapSeen: () -> Unit = {},
    logWeight: Boolean = false,
    onLogWeightSeen: () -> Unit = {},
    finished: Finished? = null,
    onFinishedSeen: () -> Unit = {},
    initialKey: String = TODAY,
    initialEntry: EntryTarget? = null,
    initialEditing: Boolean = false,
) {
    var key by rememberSaveable { mutableStateOf(initialKey) }
    var entry by rememberSaveable(stateSaver = EntryTargetSaver) { mutableStateOf(initialEntry) }
    var newType by rememberSaveable { mutableStateOf(false) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(initialEditing) }
    var logging by rememberSaveable { mutableStateOf(false) }
    // A habit just saved, shown until the saved data arrives (the store writes off the main thread).
    var justSaved by remember { mutableStateOf<Habit?>(null) }
    var justSavedMedication by remember { mutableStateOf<Medication?>(null) }
    // Bumped after an edit, so an open workout page reads its workout again.
    var edits by remember { mutableIntStateOf(0) }

    LaunchedEffect(openHabit) {
        openHabit?.let {
            key = HABIT + it
            onOpenHabitSeen()
        }
    }
    LaunchedEffect(openMedications) {
        if (openMedications) {
            key = MEDICATIONS
            onOpenMedicationsSeen()
        }
    }
    LaunchedEffect(openRecap) {
        openRecap?.let {
            key = RECAP + it.toEpochDay()
            onOpenRecapSeen()
        }
    }
    LaunchedEffect(logWeight) {
        if (logWeight) {
            entry = EntryTarget(Metric.Weight.key)
            onLogWeightSeen()
        }
    }
    LaunchedEffect(finished) {
        finished?.let {
            key = if (it.id != null) FINISHED + it.id else TODAY
            onFinishedSeen()
        }
    }
    LaunchedEffect(openWorkout, state.strength.data.active != null) {
        if (openWorkout) {
            key = if (state.data.workout != null) WORKOUT else STRENGTH + StrengthRoute.LOG
            onOpenWorkoutSeen()
        }
    }

    fun back() {
        key =
            when {
                key.startsWith(EDIT_HABIT) -> HABIT + key.removePrefix(EDIT_HABIT)
                key.startsWith(HABIT) || key == NEW_HABIT -> HABITS
                key.startsWith(EDIT_MEDICATION) -> MEDICATION + key.removePrefix(EDIT_MEDICATION)
                key.startsWith(MEDICATION) || key == NEW_MEDICATION -> MEDICATIONS
                key.startsWith(SESSION) -> SERIES + Metric.Exercise.key
                else -> TODAY
            }
    }
    // Back leaves editing Today before it leaves the app.
    if (key == TODAY && editing) BackHandler { editing = false }

    fun add(target: AddTarget) =
        when (target) {
            is AddTarget.Series -> entry = EntryTarget(target.key)
            AddTarget.More -> choosing = true
            AddTarget.Habit -> key = NEW_HABIT
            AddTarget.Medication -> key = NEW_MEDICATION
        }

    TesseraPageTransition(
        key,
        depth = ::healthDepth,
        modifier = modifier,
        onBack = if (key != TODAY) ::back else null,
        label = "screen",
    ) { current ->
        when {
            current == TODAY -> {
                TodayScreen(
                    state = state,
                    snackbar = snackbar,
                    onOpen = { key = if (it == Dashboard.HABITS) HABITS else SERIES + it },
                    onHabits = { key = HABITS },
                    onMedications = { key = MEDICATIONS },
                    onMedication = { key = MEDICATION + it },
                    onFixCritical = actions::fixCritical,
                    onAnswer = actions::answerDoses,
                    onTake = { actions.takeNeeded(it) },
                    editing = editing,
                    onEditing = { editing = it },
                    onPrefs = actions::updatePrefs,
                    onLog = { logging = true },
                    onStart = { key = if (state.data.workout != null) WORKOUT else STRENGTH + StrengthRoute.HOME },
                    onWorkout = { key = WORKOUT },
                    onStrength = { key = STRENGTH + StrengthRoute.LOG },
                    onAdd = ::add,
                    onCheckIn = { id, delta -> actions.checkIn(id, state.today, delta) },
                    onConnect = actions::connect,
                    onCountSteps = actions::countSteps,
                    onSettings = actions::openSettings,
                    onRecap = { key = RECAP + Recaps.lastWeek(state.today).toEpochDay() },
                )
            }

            current.startsWith(RECAP) -> {
                RecapScreen(
                    state = state,
                    monday = LocalDate.ofEpochDay(current.removePrefix(RECAP).toLong()),
                    onWeek = { key = RECAP + it.toEpochDay() },
                    onBack = ::back,
                )
            }

            current.startsWith(SERIES) -> {
                MetricScreen(
                    key = current.removePrefix(SERIES),
                    state = state,
                    onBack = ::back,
                    onAdd = { entry = EntryTarget(it) },
                    onEdit = { k, r -> entry = EntryTarget(k, r) },
                    hourly = actions::hourly,
                    onOpenWorkout = { key = SESSION + it.id },
                )
            }

            current.startsWith(STRENGTH) -> {
                StrengthApp(
                    state = state.strength,
                    actions = strength,
                    onExit = ::back,
                    onStartTimed = {
                        actions.startWorkout(it)
                        key = WORKOUT
                    },
                    initial = current.removePrefix(STRENGTH),
                )
            }

            current.startsWith(SESSION) || current.startsWith(FINISHED) -> {
                WorkoutDetailScreen(
                    id = current.removePrefix(SESSION).removePrefix(FINISHED),
                    unit = state.units.distance,
                    source = actions,
                    onBack = ::back,
                    onEdit = { w ->
                        entry =
                            EntryTarget(
                                Metric.Exercise.key,
                                Reading(
                                    id = w.id,
                                    start = w.start,
                                    end = w.end,
                                    offset = w.offset,
                                    value = w.activeMillis / 3_600_000.0,
                                    clientId = w.clientId,
                                    workout = w.type,
                                    recorded = w.recorded,
                                ),
                            )
                    },
                    refresh = edits,
                    onDone = if (current.startsWith(FINISHED)) ::back else null,
                )
            }

            current == WORKOUT -> {
                val running = state.data.workout?.let { it to state.route }
                // As last shown, so the page keeps its workout and map while it slides away.
                var last by remember { mutableStateOf(running) }
                SideEffect { if (running != null) last = running }
                if (running == null) {
                    // Not saved yet just after Start: wait for it; gone after Finish or Discard.
                    LaunchedEffect(Unit) {
                        kotlinx.coroutines.delay(1500)
                        if (key == WORKOUT) key = TODAY
                    }
                }
                (running ?: last)?.let { (workout, route) ->
                    WorkoutScreen(
                        workout = workout,
                        onBack = ::back,
                        route = route,
                        finishing = state.finishing,
                        onAllowLocation = actions::allowLocation,
                        onLocationSettings = actions::locationSettings,
                        onPause = actions::pauseWorkout,
                        onResume = actions::resumeWorkout,
                        onFinish = actions::finishWorkout,
                        onDiscard = {
                            actions.discardWorkout()
                            key = TODAY
                        },
                    )
                }
            }

            current == MEDICATIONS -> {
                MedicationsScreen(
                    state = state,
                    onBack = ::back,
                    onOpen = { key = MEDICATION + it },
                    onNew = { key = NEW_MEDICATION },
                    onAnswer = actions::answerDoses,
                    onTake = { actions.takeNeeded(it) },
                )
            }

            current.startsWith(MEDICATION) -> {
                val id = current.removePrefix(MEDICATION)
                val medication = state.medications.medication(id) ?: justSavedMedication?.takeIf { it.id == id }
                if (medication == null) {
                    LaunchedEffect(Unit) { key = MEDICATIONS }
                } else {
                    MedicationScreen(
                        medication = medication,
                        state = state,
                        onBack = ::back,
                        onEdit = { key = EDIT_MEDICATION + id },
                        onAnswer = actions::answerDoses,
                        onTake = { actions.takeNeeded(id, it) },
                        onStock = { amount, unit -> actions.setStock(id, amount, unit) },
                        onRefill = { actions.refill(id, it) },
                        onStop = { actions.stopMedication(medication) },
                        onFixCritical = actions::fixCritical,
                        onRestart = { actions.saveMedication(medication.restart(state.today), false) },
                        onDelete = {
                            justSavedMedication = null
                            actions.deleteMedication(id)
                            key = MEDICATIONS
                        },
                    )
                }
            }

            current == NEW_MEDICATION || current.startsWith(EDIT_MEDICATION) -> {
                MedicationEditScreen(
                    medication = state.medications.medication(current.removePrefix(EDIT_MEDICATION)),
                    state = state,
                    onBack = ::back,
                    onSave = { medication, fillEarlier ->
                        actions.saveMedication(medication, fillEarlier)
                        justSavedMedication = medication
                        key = MEDICATION + medication.id
                    },
                )
            }

            current == HABITS -> {
                HabitsScreen(
                    state = state,
                    onBack = ::back,
                    onOpen = { key = HABIT + it },
                    onNew = { key = NEW_HABIT },
                    onCheckIn = { id, delta -> actions.checkIn(id, state.today, delta) },
                )
            }

            current.startsWith(HABIT) -> {
                val id = current.removePrefix(HABIT)
                val habit = state.data.habit(id) ?: justSaved?.takeIf { it.id == id }
                if (habit == null) {
                    LaunchedEffect(Unit) { key = HABITS }
                } else {
                    HabitScreen(
                        habit = habit,
                        state = state,
                        onBack = ::back,
                        onEdit = { key = EDIT_HABIT + habit.id },
                        onCheckIn = { delta -> actions.checkIn(habit.id, state.today, delta) },
                        onArchive = { actions.saveHabit(habit.copy(archived = it)) },
                        onDelete = {
                            actions.deleteHabit(habit.id)
                            key = HABITS
                        },
                    )
                }
            }

            current == NEW_HABIT || current.startsWith(EDIT_HABIT) -> {
                val existing = state.data.habit(current.removePrefix(EDIT_HABIT))
                HabitEditScreen(
                    habit = existing,
                    today = state.today,
                    onBack = ::back,
                    onSave = {
                        actions.saveHabit(it)
                        justSaved = it
                        key = HABIT + it.id
                    },
                )
            }
        }
    }

    if (logging) {
        LogSheet(
            state = state,
            onAdd = {
                logging = false
                add(it)
            },
            onDismiss = { logging = false },
        )
    }
    if (choosing) {
        AddMoreDialog(
            state = state,
            onChoose = {
                choosing = false
                entry = EntryTarget(it)
            },
            onNewType = {
                choosing = false
                newType = true
            },
            onDismiss = { choosing = false },
        )
    }
    if (newType) {
        CustomTypeDialog(
            onSave = {
                actions.saveCustomType(it)
                newType = false
                entry = EntryTarget(it.key)
            },
            onDismiss = { newType = false },
        )
    }
    entry?.let { target ->
        EntrySheet(
            target = target,
            state = state,
            onSave = {
                actions.save(it)
                entry = null
                edits++
            },
            onSaveCustom = {
                actions.saveCustom(it)
                entry = null
            },
            onDelete = { metric, id ->
                actions.delete(metric, id)
                entry = null
                // A deleted workout's page has nothing left to show.
                if (key.startsWith(SESSION) || key.startsWith(FINISHED)) back()
            },
            onDeleteCustom = {
                actions.deleteCustom(it)
                entry = null
            },
            onDismiss = { entry = null },
        )
    }
}

/** What Log adds. */
sealed interface AddTarget {
    data class Series(
        val key: String,
    ) : AddTarget

    /** The other measurements, and a new one. */
    data object More : AddTarget

    data object Habit : AddTarget

    data object Medication : AddTarget
}

/** The series key's metric, or null for a custom measurement. */
fun metricOf(key: String): Metric? = Metric.ofKey(key)

/** A custom measurement's type for a "custom:<id>" key. */
fun HealthData.customOf(key: String): CustomType? =
    if (key.startsWith(CustomType.KEY_PREFIX)) customType(key.removePrefix(CustomType.KEY_PREFIX)) else null

private val EntryTargetSaver =
    androidx.compose.runtime.saveable.Saver<EntryTarget?, List<Any?>>(
        save = { t ->
            t?.let {
                listOf(
                    it.key,
                    it.existing?.id,
                    it.existing?.start,
                    it.existing?.end,
                    it.existing?.offset,
                    it.existing?.value,
                    it.existing?.second,
                    it.existing?.clientId,
                    it.existing?.workout?.name,
                )
            }
        },
        restore = { l ->
            val key = l[0] as String
            val id = l[1] as String?
            EntryTarget(
                key,
                id?.let {
                    Reading(
                        id = it,
                        start = l[2] as Long,
                        end = l[3] as Long,
                        offset = l[4] as Int,
                        value = l[5] as Double,
                        second = l[6] as Double?,
                        clientId = l[7] as String?,
                        workout = (l[8] as String?)?.let { w -> WorkoutType.valueOf(w) },
                    )
                },
            )
        },
    )
