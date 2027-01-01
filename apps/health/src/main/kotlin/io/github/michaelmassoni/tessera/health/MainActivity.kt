package io.github.michaelmassoni.tessera.health

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.net.toUri
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.contracts.ExerciseRouteRequestContract
import androidx.health.connect.client.records.ExerciseRoute
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.michaelmassoni.tessera.core.settings.SetupGate
import io.github.michaelmassoni.tessera.core.settings.SetupSpec
import io.github.michaelmassoni.tessera.core.settings.setTesseraContent
import io.github.michaelmassoni.tessera.health.data.Availability
import io.github.michaelmassoni.tessera.health.data.Connect
import io.github.michaelmassoni.tessera.health.data.Entry
import io.github.michaelmassoni.tessera.health.data.PhoneSteps
import io.github.michaelmassoni.tessera.health.engine.ActiveWorkout
import io.github.michaelmassoni.tessera.health.engine.CustomEntry
import io.github.michaelmassoni.tessera.health.engine.CustomType
import io.github.michaelmassoni.tessera.health.engine.DoseKey
import io.github.michaelmassoni.tessera.health.engine.DoseStatus
import io.github.michaelmassoni.tessera.health.engine.DoseUnit
import io.github.michaelmassoni.tessera.health.engine.Habit
import io.github.michaelmassoni.tessera.health.engine.HealthData
import io.github.michaelmassoni.tessera.health.engine.Medication
import io.github.michaelmassoni.tessera.health.engine.MedicationData
import io.github.michaelmassoni.tessera.health.engine.Metric
import io.github.michaelmassoni.tessera.health.engine.Prefs
import io.github.michaelmassoni.tessera.health.engine.ReminderLevel
import io.github.michaelmassoni.tessera.health.engine.RoutePoint
import io.github.michaelmassoni.tessera.health.engine.Routes
import io.github.michaelmassoni.tessera.health.engine.Series
import io.github.michaelmassoni.tessera.health.engine.StepsSeen
import io.github.michaelmassoni.tessera.health.engine.Stock
import io.github.michaelmassoni.tessera.health.engine.Units
import io.github.michaelmassoni.tessera.health.engine.WorkoutDetail
import io.github.michaelmassoni.tessera.health.engine.WorkoutType
import io.github.michaelmassoni.tessera.health.engine.refill
import io.github.michaelmassoni.tessera.health.engine.strength.ActiveSession
import io.github.michaelmassoni.tessera.health.engine.strength.Routine
import io.github.michaelmassoni.tessera.health.engine.strength.Session
import io.github.michaelmassoni.tessera.health.engine.strength.StrengthData
import io.github.michaelmassoni.tessera.health.engine.take
import io.github.michaelmassoni.tessera.health.engine.tracksRoute
import io.github.michaelmassoni.tessera.health.reminders.CriticalProblem
import io.github.michaelmassoni.tessera.health.reminders.HabitReminders
import io.github.michaelmassoni.tessera.health.reminders.MedicationReminders
import io.github.michaelmassoni.tessera.health.reminders.WeeklySummary
import io.github.michaelmassoni.tessera.health.reminders.WeightReminder
import io.github.michaelmassoni.tessera.health.ui.ConnectState
import io.github.michaelmassoni.tessera.health.ui.Finished
import io.github.michaelmassoni.tessera.health.ui.HealthActions
import io.github.michaelmassoni.tessera.health.ui.HealthApp
import io.github.michaelmassoni.tessera.health.ui.HealthState
import io.github.michaelmassoni.tessera.health.ui.RouteAccess
import io.github.michaelmassoni.tessera.health.ui.RouteView
import io.github.michaelmassoni.tessera.health.ui.strength.StrengthActions
import io.github.michaelmassoni.tessera.health.ui.strength.StrengthState
import io.github.michaelmassoni.tessera.health.widget.HealthWidget
import io.github.michaelmassoni.tessera.health.workout.RouteRecorder
import io.github.michaelmassoni.tessera.health.workout.TrackService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class MainActivity : ComponentActivity() {
    private val snackbar = SnackbarHostState()
    private val connect by lazy { Connect(this) }
    private var connectState by mutableStateOf(ConnectState.Loading)
    private var readable by mutableStateOf(emptySet<Metric>())
    private var series by mutableStateOf(emptyMap<Metric, Series>())
    private var othersWriteSteps by mutableStateOf(true)
    private var today by mutableStateOf(LocalDate.now())
    private var openHabit by mutableStateOf<String?>(null)
    private var openMedications by mutableStateOf(false)
    private var critical by mutableStateOf<CriticalProblem?>(null)
    private var time by mutableStateOf(LocalTime.now())

    /** A week's summary to open (from Monday's notification), as its Monday's epoch day. */
    private var openRecap by mutableStateOf<Long?>(null)
    private var openWorkout by mutableStateOf(false)
    private var logWeight by mutableStateOf(false)

    /** Finish is writing the workout; then what it saved, for its summary (docs/health.md, After Finish). */
    private var finishing by mutableStateOf(false)
    private var finished by mutableStateOf<Finished?>(null)

    private val askHealthConnect =
        registerForActivityResult(PermissionController.createRequestPermissionResultContract()) { refresh() }

    private val askActivity =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                startCounting()
            } else {
                say(R.string.steps_permission_denied)
            }
        }

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    // A workout's page: another app's route, and heart rate (docs/health.md, Workout page).
    private var routeAnswer: CompletableDeferred<ExerciseRoute?>? = null
    private val askRoute = registerForActivityResult(ExerciseRouteRequestContract()) { routeAnswer?.complete(it) }
    private var heartAnswer: CompletableDeferred<Set<String>>? = null
    private val askHeartRate =
        registerForActivityResult(PermissionController.createRequestPermissionResultContract()) { heartAnswer?.complete(it) }

    /** Whether a walk, run, ride or hike can record its route; checked on resume and after asking. */
    private var routeAccess by mutableStateOf(RouteAccess.Recording)

    /** Location (and notifications) for a walk, run, ride or hike; recording starts once granted. */
    private val askLocation =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            checkRouteAccess()
            TrackService.startIfTracking(this)
            healthStore.current().workout?.let { askWorkoutAccessIfNeeded(it.type) }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch(Dispatchers.IO) { healthStore.load() }
        lifecycleScope.launch(Dispatchers.IO) { strengthStore.load() }
        lifecycleScope.launch(Dispatchers.IO) { medicationStore.load() }
        lifecycleScope.launch { medicationStore.data.filterNotNull().collect { checkCritical() } }
        if (savedInstanceState == null) handle(intent)
        // Monday's summary: set on every start, so a new install or an update has its alarm.
        lifecycleScope.launch(Dispatchers.IO) { WeeklySummary.schedule(this@MainActivity) }
        // The weight reminder too: a restored backup may have turned it on.
        lifecycleScope.launch(Dispatchers.IO) { WeightReminder.schedule(this@MainActivity) }
        // A new day while Health is open: Today moves on at midnight, not only when reopened.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    val next = LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault())
                    delay(
                        java.time.Duration
                            .between(java.time.ZonedDateTime.now(), next)
                            .toMillis()
                            .coerceAtLeast(1_000),
                    )
                    today = LocalDate.now()
                    time = LocalTime.now()
                    refresh()
                }
            }
        }
        val actions = Actions()
        val strength = Strength()
        setTesseraContent {
            SetupGate(SetupSpec(offerRestore = true)) {
                val data by healthStore.data.collectAsStateWithLifecycle()
                val loaded = data ?: HealthData()
                val medications by medicationStore.data.collectAsStateWithLifecycle()
                val lifting by strengthStore.data.collectAsStateWithLifecycle()
                val liftingData = lifting ?: StrengthData()
                val library = remember(lifting != null, liftingData.custom, liftingData.names) { strengthStore.library(liftingData) }
                val live by RouteRecorder.live.collectAsStateWithLifecycle()
                val units = loaded.prefs.units ?: Units.forCountry(LocalConfiguration.current.locales[0].country)
                val route =
                    if (live.workoutStart == loaded.workout?.start) {
                        RouteView(live.points, live.here, units.distance, routeAccess)
                    } else {
                        RouteView(unit = units.distance, access = routeAccess)
                    }
                HealthApp(
                    state =
                        HealthState(
                            today = today,
                            data = loaded,
                            units = units,
                            connect = connectState,
                            readable = readable,
                            series = series,
                            offerSteps =
                                data != null && loaded.prefs.countSteps == null && !othersWriteSteps &&
                                    PhoneSteps.hasSensor(this),
                            strength = StrengthState(liftingData, library),
                            route = route,
                            finishing = finishing,
                            medications = medications ?: MedicationData(),
                            time = time,
                            critical = critical,
                        ),
                    actions = actions,
                    strength = strength,
                    snackbar = snackbar,
                    openHabit = openHabit,
                    onOpenHabitSeen = { openHabit = null },
                    openMedications = openMedications,
                    onOpenMedicationsSeen = { openMedications = false },
                    openRecap = openRecap?.let(LocalDate::ofEpochDay),
                    onOpenRecapSeen = { openRecap = null },
                    logWeight = logWeight,
                    onLogWeightSeen = { logWeight = false },
                    openWorkout = openWorkout,
                    onOpenWorkoutSeen = { openWorkout = false },
                    finished = finished,
                    onFinishedSeen = { finished = null },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        today = LocalDate.now()
        time = LocalTime.now()
        refresh()
        checkRouteAccess()
        checkCritical()
        // After the system ended the process mid-walk: carry on recording (it can only start from the foreground).
        TrackService.startIfTracking(this)
        lifecycleScope.launch(Dispatchers.IO) { healthStore.current().workout?.let { RouteRecorder.load(this@MainActivity, it.start) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        intent?.getStringExtra(EXTRA_HABIT)?.let { openHabit = it }
        if (intent?.getBooleanExtra(EXTRA_MEDICATIONS, false) == true) {
            intent.removeExtra(EXTRA_MEDICATIONS)
            openMedications = true
        }
        intent?.getLongExtra(EXTRA_RECAP, -1)?.takeIf { it >= 0 }?.let { openRecap = it }
        if (intent?.getBooleanExtra(EXTRA_LOG_WEIGHT, false) == true) {
            intent.removeExtra(EXTRA_LOG_WEIGHT)
            logWeight = true
        }
        if (intent?.getBooleanExtra(EXTRA_OPEN_WORKOUT, false) == true) {
            intent.removeExtra(EXTRA_OPEN_WORKOUT)
            openWorkout = true
        }
        if (intent?.getBooleanExtra(EXTRA_ASK_BACKGROUND, false) == true) {
            intent.removeExtra(EXTRA_ASK_BACKGROUND)
            // Health Connect's screen lists only what's missing; nothing shows if all is granted.
            if (connect.availability() == Availability.Available) {
                lifecycleScope.launch {
                    val perms = withContext(Dispatchers.IO) { connect.permissions() }
                    askHealthConnect.launch(perms)
                }
            }
        }
    }

    /** Reads what Health may read, and every series, again. */
    private fun refresh() {
        lifecycleScope.launch {
            val (state, metrics, loaded, others) =
                withContext(Dispatchers.IO) {
                    when (connect.availability()) {
                        Availability.NeedsInstall -> {
                            Quad(ConnectState.NeedsInstall, emptySet(), emptyMap(), true)
                        }

                        Availability.Unavailable -> {
                            Quad(ConnectState.Unavailable, emptySet(), emptyMap(), true)
                        }

                        Availability.Available -> {
                            // Steps counted since the last read show straight away.
                            if (healthStore.current().prefs.countSteps == true) PhoneSteps.record(this@MainActivity)
                            val metrics = connect.readable()
                            Quad(
                                if (metrics.isEmpty()) ConnectState.NeedsPermission else ConnectState.Ready,
                                metrics,
                                connect.load(metrics),
                                Metric.Steps !in metrics || connect.othersWriteSteps(),
                            )
                        }
                    }
                }
            connectState = state
            readable = metrics
            series = loaded
            othersWriteSteps = others
            // The widget shows this total until it can read one itself (docs/health.md, Widget).
            if (Metric.Steps in metrics) {
                val day = LocalDate.now()
                val steps =
                    loaded[Metric.Steps]
                        ?.days
                        ?.get(day)
                        ?.value
                        ?.toLong() ?: 0L
                withContext(Dispatchers.IO) {
                    healthStore.saveStepsSeen(StepsSeen(day.toEpochDay(), steps))
                    HealthWidget.refresh(this@MainActivity)
                }
            }
        }
    }

    private data class Quad(
        val state: ConnectState,
        val metrics: Set<Metric>,
        val series: Map<Metric, Series>,
        val othersWriteSteps: Boolean,
    )

    private fun say(message: Int) {
        lifecycleScope.launch { snackbar.showSnackbar(getString(message)) }
    }

    private fun change(transform: (HealthData) -> HealthData) {
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) { healthStore.update(transform) }
            if (!ok) snackbar.showSnackbar(getString(R.string.save_failed))
        }
    }

    private fun changeMedications(transform: (MedicationData) -> MedicationData) {
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) { medicationStore.update(transform) }
            if (!ok) snackbar.showSnackbar(getString(R.string.save_failed))
        }
    }

    private fun startCounting() {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                // Once saved, so the worker sees it on.
                healthStore.update { it.copy(prefs = it.prefs.copy(countSteps = true)) }
                PhoneSteps.sync(this@MainActivity)
            }
            refresh()
        }
    }

    private inner class Actions : HealthActions {
        override fun connect() {
            when (connect.availability()) {
                Availability.Available -> {
                    lifecycleScope.launch {
                        val perms = withContext(Dispatchers.IO) { connect.permissions() }
                        askHealthConnect.launch(perms)
                    }
                }

                Availability.NeedsInstall -> {
                    runCatching {
                        startActivity(
                            Intent(
                                Intent.ACTION_VIEW,
                                "market://details?id=$HEALTH_CONNECT_PACKAGE&url=healthconnect%3A%2F%2Fonboarding".toUri(),
                            ),
                        )
                    }.onFailure { say(R.string.no_app_store) }
                }

                Availability.Unavailable -> {}
            }
        }

        override fun save(entry: Entry) {
            lifecycleScope.launch {
                val ok = withContext(Dispatchers.IO) { connect.save(entry) } != null
                if (ok && entry.metric == Metric.Weight) WeightReminder.clear(this@MainActivity)
                if (ok) refresh() else snackbar.showSnackbar(getString(R.string.save_failed_connect))
            }
        }

        override fun delete(
            metric: Metric,
            clientId: String,
        ) {
            lifecycleScope.launch {
                val ok = withContext(Dispatchers.IO) { connect.delete(metric, clientId) }
                if (ok) refresh() else snackbar.showSnackbar(getString(R.string.save_failed_connect))
            }
        }

        override fun saveCustom(entry: CustomEntry) = change { it.saveEntry(entry) }

        override fun deleteCustom(id: String) = change { it.deleteEntry(id) }

        override fun saveCustomType(type: CustomType) = change { it.saveCustomType(type) }

        override fun checkIn(
            habitId: String,
            date: LocalDate,
            delta: Int,
        ) = change { it.checkIn(habitId, date, delta) }

        override fun saveHabit(habit: Habit) {
            change { it.saveHabit(habit) }
            HabitReminders.schedule(this@MainActivity, habit)
            if (habit.reminder != null) askNotificationsIfNeeded()
        }

        override fun deleteHabit(id: String) {
            change { it.deleteHabit(id) }
            HabitReminders.cancel(this@MainActivity, id)
        }

        override fun saveMedication(
            medication: Medication,
            fillEarlier: Boolean,
        ) {
            changeMedications { data ->
                val saved = data.save(medication)
                if (fillEarlier) {
                    saved.answer(saved.unrecorded(medication).map { it.key }, DoseStatus.Taken, LocalDateTime.now(), ZoneId.systemDefault())
                } else {
                    saved
                }
            }
            if (medication.reminder != ReminderLevel.Off) askNotificationsIfNeeded()
        }

        override fun stopMedication(medication: Medication) = changeMedications { it.stop(medication, LocalDate.now()) }

        override fun deleteMedication(id: String) = changeMedications { it.delete(id) }

        override fun fixCritical() {
            val intent =
                when (critical ?: return) {
                    CriticalProblem.Notifications -> {
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    }

                    CriticalProblem.Silenced -> {
                        Intent(
                            Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS,
                        ).putExtra(Settings.EXTRA_CHANNEL_ID, MedicationReminders.CRITICAL_CHANNEL)
                    }

                    CriticalProblem.Late -> {
                        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, "package:$packageName".toUri())
                    }
                }
            val _ = runCatching { startActivity(intent.putExtra(Settings.EXTRA_APP_PACKAGE, packageName)) }
        }

        override fun answerDoses(
            keys: List<DoseKey>,
            status: DoseStatus?,
        ) = changeMedications { it.answer(keys, status, LocalDateTime.now(), ZoneId.systemDefault()) }

        override fun takeNeeded(
            id: String,
            at: LocalDateTime?,
        ) {
            val now = LocalDateTime.now()
            changeMedications { it.take(id, minOf(at ?: now, now), ZoneId.systemDefault()) }
        }

        override fun setStock(
            id: String,
            amount: Double?,
            unit: DoseUnit,
        ) {
            val stock = amount?.let { Stock(it, System.currentTimeMillis(), unit) }
            changeMedications { data -> data.medication(id)?.let { data.save(it.copy(stock = stock)) } ?: data }
            if (stock != null) askNotificationsIfNeeded()
        }

        override fun refill(
            id: String,
            amount: Double,
        ) = changeMedications { it.refill(id, amount, System.currentTimeMillis(), LocalDate.now()) }

        override fun countSteps(on: Boolean) {
            when {
                !on -> {
                    change { it.copy(prefs = it.prefs.copy(countSteps = false)) }
                    lifecycleScope.launch(Dispatchers.IO) { PhoneSteps.sync(this@MainActivity) }
                }

                PhoneSteps.permitted(this@MainActivity) -> {
                    startCounting()
                }

                else -> {
                    askActivity.launch(Manifest.permission.ACTIVITY_RECOGNITION)
                }
            }
        }

        override fun openSettings() {
            startActivity(Intent(this@MainActivity, SettingsActivity::class.java))
        }

        override fun startWorkout(type: WorkoutType) {
            val now = System.currentTimeMillis()
            lifecycleScope.launch {
                val saved = withContext(Dispatchers.IO) { healthStore.update { it.copy(workout = ActiveWorkout(type, now)) } }
                if (!saved) snackbar.showSnackbar(getString(R.string.save_failed))
                // Outdoors: location first, to map the route (with notifications in one go); Health
                // Connect is asked after it, so two screens don't compete.
                if (saved && type.tracksRoute) {
                    withContext(Dispatchers.IO) { RouteRecorder.clear(this@MainActivity) }
                    if (TrackService.permitted(this@MainActivity)) {
                        TrackService.startIfTracking(this@MainActivity)
                        askNotificationsIfNeeded()
                        askWorkoutAccessIfNeeded(type)
                    } else {
                        askLocation.launch(locationPermissions())
                    }
                } else {
                    askNotificationsIfNeeded()
                    askWorkoutAccessIfNeeded(type)
                }
            }
        }

        override fun pauseWorkout() {
            val now = System.currentTimeMillis()
            change { d -> d.copy(workout = d.workout?.pause(now)) }
        }

        override fun resumeWorkout() {
            val now = System.currentTimeMillis()
            change { d -> d.copy(workout = d.workout?.resume(now)) }
        }

        override fun finishWorkout() {
            if (finishing) return
            finishing = true
            val now = System.currentTimeMillis()
            lifecycleScope.launch {
                try {
                    finish(now)
                } finally {
                    finishing = false
                }
            }
        }

        private suspend fun finish(now: Long) {
            val workout = withContext(Dispatchers.IO) { healthStore.current().workout } ?: return
            val done = workout.finish(now)
            val route =
                if (workout.type.tracksRoute) {
                    withContext(Dispatchers.IO) { RouteRecorder.load(this@MainActivity, workout.start).points }
                } else {
                    emptyList()
                }
            // Lines only: a lone fix (one left behind by a jump) isn't part of the route.
            val lines = Routes.segments(route, done.pauses).filter { it.size > 1 }
            val metres = Routes.distance(lines)
            val entry =
                Entry(
                    metric = Metric.Exercise,
                    time = Instant.ofEpochMilli(done.start),
                    end = Instant.ofEpochMilli(done.end),
                    workout = done.type,
                    pauses = done.pauses,
                    timed = true,
                )
            val id = withContext(Dispatchers.IO) { connect.save(entry, lines.flatten(), metres) }
            if (id == null) {
                // Kept, paused, so it can be saved once Health may write exercise.
                change { d -> d.copy(workout = d.workout?.pause(now)) }
                finished = Finished(null)
                say(R.string.workout_permission)
                return
            }
            // Its summary, if Health may read it back; otherwise Today says it was saved.
            val readable = withContext(Dispatchers.IO) { Metric.Exercise in connect.readable() }
            finished = Finished(id.takeIf { readable })
            val cleared =
                withContext(Dispatchers.IO) {
                    healthStore.update { it.copy(workout = null) }.also { RouteRecorder.clear(this@MainActivity) }
                }
            refresh()
            if (!cleared) {
                say(R.string.save_failed)
            } else if (!readable) {
                say(R.string.workout_saved)
            }
        }

        override fun discardWorkout() {
            change { it.copy(workout = null) }
            lifecycleScope.launch(Dispatchers.IO) { RouteRecorder.clear(this@MainActivity) }
        }

        override fun allowLocation() {
            // Asked twice and refused: Android no longer shows the question, so open the app's settings.
            if (!shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION) && askedLocation) {
                startActivity(
                    Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri()),
                )
            } else {
                askLocation.launch(locationPermissions())
            }
            askedLocation = true
        }

        override fun locationSettings() {
            startActivity(Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS))
        }

        override fun updatePrefs(transform: (Prefs) -> Prefs) = change { it.copy(prefs = transform(it.prefs)) }

        override suspend fun hourly(
            metric: Metric,
            date: LocalDate,
        ): Map<Int, Double> = withContext(Dispatchers.IO) { connect.hourly(metric, date) }

        override suspend fun workout(id: String): WorkoutDetail? = withContext(Dispatchers.IO) { connect.workoutDetail(id) }

        override suspend fun routeConsent(id: String): List<RoutePoint>? {
            val answer = CompletableDeferred<ExerciseRoute?>()
            routeAnswer = answer
            askRoute.launch(id)
            return answer.await()?.let(Connect::routePoints)
        }

        override suspend fun allowHeartRate(): Boolean {
            val answer = CompletableDeferred<Set<String>>()
            heartAnswer = answer
            askHeartRate.launch(setOf(Connect.READ_HEART_RATE))
            return Connect.READ_HEART_RATE in answer.await()
        }
    }

    /**
     * Asks Health Connect now for what Finish will need, so the workout isn't stuck at the end:
     * exercise, and for a walk, run, ride or hike its route and distance (new in 1.5.0, so asked
     * even when exercise was granted before).
     */
    private fun askWorkoutAccessIfNeeded(type: WorkoutType) {
        lifecycleScope.launch {
            if (connect.availability() != Availability.Available) return@launch
            val missing =
                withContext(Dispatchers.IO) {
                    !connect.canWrite(Metric.Exercise) || (type.tracksRoute && !connect.canWriteRoutes())
                }
            if (missing) askHealthConnect.launch(withContext(Dispatchers.IO) { connect.permissions() })
        }
    }

    private var askedLocation = false

    /** Precise location, which Android asks with approximate; notifications too, for the live notification. */
    private fun locationPermissions(): Array<String> =
        listOfNotNull(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.POST_NOTIFICATIONS else null,
        ).toTypedArray()

    private fun checkRouteAccess() {
        routeAccess =
            when {
                !TrackService.permitted(this) -> RouteAccess.Denied
                !getSystemService(LocationManager::class.java).isProviderEnabled(LocationManager.GPS_PROVIDER) -> RouteAccess.LocationOff
                else -> RouteAccess.Recording
            }
    }

    /** Looks again at what Critical reminders need: a medication or a setting may have changed. */
    private fun checkCritical() {
        lifecycleScope.launch { critical = withContext(Dispatchers.IO) { MedicationReminders.problem(this@MainActivity) } }
    }

    /** Asks for notifications, for the live notification and the rest timer, if not granted yet. */
    private fun askNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    /** Asks for Health Connect's exercise permission when missing, so finishing a workout can save it. */
    private fun askExerciseIfNeeded() {
        lifecycleScope.launch {
            if (connect.availability() == Availability.Available &&
                !withContext(Dispatchers.IO) { connect.canWrite(Metric.Exercise) }
            ) {
                askHealthConnect.launch(withContext(Dispatchers.IO) { connect.permissions() })
            }
        }
    }

    private inner class Strength : StrengthActions {
        override fun update(change: (StrengthData) -> StrengthData) = strengthStore.update(change)

        override fun start(session: ActiveSession) {
            strengthStore.update { it.copy(active = session) }
            askNotificationsIfNeeded()
            askExerciseIfNeeded()
        }

        override fun save(
            session: Session,
            routine: Routine?,
        ) {
            strengthStore.update { d ->
                d.copy(
                    sessions = (d.sessions.filter { it.id != session.id } + session).sortedByDescending { it.start },
                    active = d.active?.takeIf { it.id != session.id },
                    routines = if (routine == null) d.routines else d.routines.map { if (it.id == routine.id) routine else it },
                )
            }
            lifecycleScope.launch {
                // Health Connect gets the session too, so it counts in Exercise (docs/health.md, Finish).
                val entry =
                    Entry(
                        metric = Metric.Exercise,
                        time = Instant.ofEpochMilli(session.start),
                        end = Instant.ofEpochMilli(session.end),
                        workout = WorkoutType.Strength,
                        pauses = emptyList(),
                        timed = true,
                        // From the session's id: saving it again after an edit replaces it, not adds one.
                        clientId = "strength-${session.id}",
                    )
                val written =
                    connect.availability() == Availability.Available && withContext(Dispatchers.IO) { connect.save(entry) } != null
                if (written) refresh()
                snackbar.showSnackbar(getString(R.string.workout_saved))
            }
        }

        override fun delete(session: Session) {
            strengthStore.update { d -> d.copy(sessions = d.sessions.filter { it.id != session.id }) }
            lifecycleScope.launch {
                // Workouts saved before 1.5.0 had a random id and stay in Health Connect.
                if (connect.availability() == Availability.Available &&
                    withContext(Dispatchers.IO) { connect.delete(Metric.Exercise, "strength-${session.id}") }
                ) {
                    refresh()
                }
            }
        }
    }

    companion object {
        /** From a habit reminder: the habit to open. */
        const val EXTRA_HABIT = "io.github.michaelmassoni.tessera.health.HABIT"

        /** From a medication reminder: opens the Medications page. */
        const val EXTRA_MEDICATIONS = "io.github.michaelmassoni.tessera.health.MEDICATIONS"
        const val EXTRA_LOG_WEIGHT = "io.github.michaelmassoni.tessera.health.LOG_WEIGHT"
        const val EXTRA_RECAP = "io.github.michaelmassoni.tessera.health.RECAP"

        /** From the live workout notification: open the workout in progress. */
        const val EXTRA_OPEN_WORKOUT = "io.github.michaelmassoni.tessera.health.OPEN_WORKOUT"

        /** From the widget's steps row: ask for the permission to read steps in the background. */
        const val EXTRA_ASK_BACKGROUND = "io.github.michaelmassoni.tessera.health.ASK_BACKGROUND"
        const val HEALTH_CONNECT_PACKAGE = "com.google.android.apps.healthdata"
    }
}
