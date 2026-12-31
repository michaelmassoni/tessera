package io.github.michaelmassoni.tessera.health.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import io.github.michaelmassoni.tessera.core.design.TesseraPreviews
import io.github.michaelmassoni.tessera.core.design.TesseraTheme
import io.github.michaelmassoni.tessera.health.data.Entry
import io.github.michaelmassoni.tessera.health.engine.ActiveWorkout
import io.github.michaelmassoni.tessera.health.engine.CheckIn
import io.github.michaelmassoni.tessera.health.engine.Course
import io.github.michaelmassoni.tessera.health.engine.CustomEntry
import io.github.michaelmassoni.tessera.health.engine.CustomType
import io.github.michaelmassoni.tessera.health.engine.Dashboard
import io.github.michaelmassoni.tessera.health.engine.Day
import io.github.michaelmassoni.tessera.health.engine.DistanceUnit
import io.github.michaelmassoni.tessera.health.engine.DoseForm
import io.github.michaelmassoni.tessera.health.engine.DoseKey
import io.github.michaelmassoni.tessera.health.engine.DoseStatus
import io.github.michaelmassoni.tessera.health.engine.DoseTime
import io.github.michaelmassoni.tessera.health.engine.DoseUnit
import io.github.michaelmassoni.tessera.health.engine.Habit
import io.github.michaelmassoni.tessera.health.engine.HealthData
import io.github.michaelmassoni.tessera.health.engine.HeartSample
import io.github.michaelmassoni.tessera.health.engine.Kind
import io.github.michaelmassoni.tessera.health.engine.Medication
import io.github.michaelmassoni.tessera.health.engine.MedicationData
import io.github.michaelmassoni.tessera.health.engine.MedicationKind
import io.github.michaelmassoni.tessera.health.engine.Metric
import io.github.michaelmassoni.tessera.health.engine.PlanFrom
import io.github.michaelmassoni.tessera.health.engine.Prefs
import io.github.michaelmassoni.tessera.health.engine.Reading
import io.github.michaelmassoni.tessera.health.engine.Recaps
import io.github.michaelmassoni.tessera.health.engine.ReminderLevel
import io.github.michaelmassoni.tessera.health.engine.Repeat
import io.github.michaelmassoni.tessera.health.engine.RoutePoint
import io.github.michaelmassoni.tessera.health.engine.RouteState
import io.github.michaelmassoni.tessera.health.engine.Schedule
import io.github.michaelmassoni.tessera.health.engine.Series
import io.github.michaelmassoni.tessera.health.engine.Span
import io.github.michaelmassoni.tessera.health.engine.Stock
import io.github.michaelmassoni.tessera.health.engine.Summaries
import io.github.michaelmassoni.tessera.health.engine.TileSize
import io.github.michaelmassoni.tessera.health.engine.TileSpec
import io.github.michaelmassoni.tessera.health.engine.Units
import io.github.michaelmassoni.tessera.health.engine.WorkoutDetail
import io.github.michaelmassoni.tessera.health.engine.WorkoutType
import io.github.michaelmassoni.tessera.health.engine.take
import io.github.michaelmassoni.tessera.health.reminders.CriticalProblem
import io.github.michaelmassoni.tessera.health.ui.strength.NoStrength
import io.github.michaelmassoni.tessera.health.widget.HealthWidgetSettings
import io.github.michaelmassoni.tessera.health.widget.HealthWidgetSettingsScreen
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.math.sin

private val today = LocalDate.of(2026, 12, 1)
private const val OFFSET = 36_000

private fun millis(
    date: LocalDate,
    hour: Int,
) = date.atTime(hour, 0).toInstant(ZoneOffset.ofTotalSeconds(OFFSET)).toEpochMilli()

private val steps = Series((0L..60).associate { today.minusDays(it) to Day(if (it == 0L) 6240.0 else 7000 + 2500 * sin(it.toDouble())) })

private val weightReadings =
    (0L..40 step 3).map { back ->
        val date = today.minusDays(back)
        Reading("w$back", millis(date, 7), millis(date, 7), OFFSET, 74.0 + back * 0.04 + sin(back.toDouble()) * 0.3, clientId = "w$back")
    }

private val pressureReadings =
    (1L..20 step 4).map { back ->
        val date = today.minusDays(back)
        Reading("bp$back", millis(date, 8), millis(date, 8), OFFSET, 118.0 + back % 7, 78.0 + back % 5, clientId = "bp$back")
    }

private val sleepReadings =
    (0L..20).map { back ->
        val end = millis(today.minusDays(back), 7)
        val hours = 7 + sin(back.toDouble()) * 0.8
        Reading("s$back", end - (hours * 3_600_000).toLong(), end, OFFSET, hours, clientId = "s$back")
    }

private val workoutReadings =
    listOf(0L to WorkoutType.Run, 2L to WorkoutType.Strength, 3L to WorkoutType.Walk, 6L to WorkoutType.Run).map { (back, type) ->
        val start = millis(today.minusDays(back), 7)
        Reading("x$back", start, start + 2_400_000L, OFFSET, 2_400_000 / 3_600_000.0, clientId = "x$back", workout = type)
    }

private val habits =
    listOf(
        Habit.create("read", "Read 20 minutes", Schedule.Daily, today.minusWeeks(10)).copy(reminder = 21 * 60),
        Habit.create("stretch", "Stretch", Schedule.Weekdays(setOf(1, 2, 3, 4, 5)), today.minusWeeks(6)),
        Habit.create("water", "Glass of water", Schedule.Daily, today.minusWeeks(3), target = 8),
        Habit.create("run", "Run", Schedule.PerWeek(3), today.minusWeeks(8)),
    )

private val checkIns =
    (1L..70).flatMap { back ->
        val day = today.minusDays(back).toEpochDay()
        listOfNotNull(
            CheckIn("read", day).takeIf { back % 9 != 0L },
            CheckIn("stretch", day).takeIf { back % 4 != 0L },
            CheckIn("water", day, 8).takeIf { back < 21 },
            CheckIn("run", day).takeIf { back % 3 == 0L },
        )
    } + listOf(CheckIn("read", today.toEpochDay()), CheckIn("water", today.toEpochDay(), 3))

private val mood = CustomType("mood", "Mood", scale = true)

private val sampleData =
    HealthData(
        habits = habits,
        checkIns = checkIns,
        customTypes = listOf(mood),
        customEntries = (0L..12).map { CustomEntry("m$it", "mood", millis(today.minusDays(it), 20), OFFSET, (3 + it % 3).toDouble()) },
        prefs = Prefs(countSteps = true),
    )

private fun series(
    readings: List<Reading>,
    kind: Kind,
) = Series(Summaries.daily(readings, kind), readings.sortedByDescending { it.start })

private val sample =
    HealthState(
        today = today,
        data = sampleData,
        units = Units(),
        connect = ConnectState.Ready,
        readable = Metric.entries.toSet(),
        series =
            mapOf(
                Metric.Steps to steps,
                Metric.Weight to series(weightReadings, Kind.Reading),
                Metric.BloodPressure to series(pressureReadings, Kind.Reading),
                Metric.Sleep to series(sleepReadings, Kind.Duration),
                Metric.Exercise to series(workoutReadings, Kind.Duration),
            ),
    )

private object NoActions : HealthActions {
    override fun connect() = Unit

    override fun save(entry: Entry) = Unit

    override fun delete(
        metric: Metric,
        clientId: String,
    ) = Unit

    override fun saveCustom(entry: CustomEntry) = Unit

    override fun deleteCustom(id: String) = Unit

    override fun saveCustomType(type: CustomType) = Unit

    override fun checkIn(
        habitId: String,
        date: LocalDate,
        delta: Int,
    ) = Unit

    override fun saveHabit(habit: Habit) = Unit

    override fun deleteHabit(id: String) = Unit

    override fun saveMedication(
        medication: Medication,
        fillEarlier: Boolean,
    ) = Unit

    override fun stopMedication(medication: Medication) = Unit

    override fun deleteMedication(id: String) = Unit

    override fun fixCritical() = Unit

    override fun answerDoses(
        keys: List<DoseKey>,
        status: DoseStatus?,
    ) = Unit

    override fun takeNeeded(
        id: String,
        at: LocalDateTime?,
    ) = Unit

    override fun setStock(
        id: String,
        amount: Double?,
        unit: DoseUnit,
    ) = Unit

    override fun refill(
        id: String,
        amount: Double,
    ) = Unit

    override fun countSteps(on: Boolean) = Unit

    override fun openSettings() = Unit

    override fun startWorkout(type: WorkoutType) = Unit

    override fun pauseWorkout() = Unit

    override fun resumeWorkout() = Unit

    override fun finishWorkout() = Unit

    override fun discardWorkout() = Unit

    override fun allowLocation() = Unit

    override fun locationSettings() = Unit

    override fun updatePrefs(transform: (Prefs) -> Prefs) = Unit

    // A morning walk and an afternoon's steps.
    override suspend fun hourly(
        metric: Metric,
        date: LocalDate,
    ): Map<Int, Double> = mapOf(7 to 420.0, 8 to 1850.0, 9 to 310.0, 12 to 760.0, 13 to 540.0, 15 to 980.0, 17 to 1380.0)

    override suspend fun workout(id: String): WorkoutDetail? = null

    override suspend fun routeConsent(id: String): List<RoutePoint>? = null

    override suspend fun allowHeartRate() = false
}

@Composable
private fun App(
    state: HealthState = sample,
    key: String = TODAY,
    editing: Boolean = false,
) {
    TesseraTheme(dynamicColor = false) {
        HealthApp(
            state = state,
            actions = NoActions,
            strength = NoStrength,
            snackbar = remember { SnackbarHostState() },
            initialKey = key,
            initialEditing = editing,
        )
    }
}

@TesseraPreviews
@Composable
private fun TodayPreview() = App()

@TesseraPreviews
@Composable
private fun TodayFirstRunPreview() =
    App(
        HealthState(
            today = today,
            data = HealthData(),
            units = Units(),
            connect = ConnectState.Ready,
            readable = Metric.entries.toSet(),
            series = mapOf(Metric.Steps to Series(mapOf(today to Day(1204.0)))),
            offerSteps = true,
        ),
    )

@TesseraPreviews
@Composable
private fun TodayNoHealthConnectPreview() =
    App(HealthState(today = today, data = sampleData.copy(habits = emptyList()), units = Units(), connect = ConnectState.NeedsInstall))

@TesseraPreviews
@Composable
private fun StepsPreview() = App(key = SERIES + Metric.Steps.key)

@TesseraPreviews
@Composable
private fun WeightPreview() = App(key = SERIES + Metric.Weight.key)

@TesseraPreviews
@Composable
private fun BloodPressurePreview() = App(key = SERIES + Metric.BloodPressure.key)

@TesseraPreviews
@Composable
private fun SleepPreview() = App(key = SERIES + Metric.Sleep.key)

@TesseraPreviews
@Composable
private fun HabitsPreview() = App(key = HABITS)

@TesseraPreviews
@Composable
private fun HabitPreview() = App(key = HABIT + "read")

// A weekly target: done days only, no missed ones.
@TesseraPreviews
@Composable
private fun HabitWeeklyPreview() = App(key = HABIT + "run")

// Eight a day, three so far: today is part done and ringed.
@TesseraPreviews
@Composable
private fun HabitPartPreview() = App(key = HABIT + "water")

@TesseraPreviews
@Composable
private fun HabitEditPreview() = App(key = EDIT_HABIT + "stretch")

@TesseraPreviews
@Composable
private fun EntryWeightPreview() {
    TesseraTheme(dynamicColor = false) {
        Surface { EntryForm(EntryTarget(Metric.Weight.key), sample, {}, {}, { _, _ -> }, {}, now = millis(today, 9)) }
    }
}

@TesseraPreviews
@Composable
private fun EntryBloodPressurePreview() {
    TesseraTheme(dynamicColor = false) {
        Surface {
            EntryForm(
                EntryTarget(Metric.BloodPressure.key, pressureReadings.first()),
                sample,
                {},
                {},
                { _, _ -> },
                {},
                now = millis(today, 9),
            )
        }
    }
}

@TesseraPreviews
@Composable
private fun EntryMoodPreview() {
    TesseraTheme(dynamicColor = false) {
        Surface { EntryForm(EntryTarget(mood.key), sample, {}, {}, { _, _ -> }, {}, now = millis(today, 9)) }
    }
}

// Plain rows on the dialog's surface, in both themes (as core:settings' choice dialogs).
@TesseraPreviews
@Composable
private fun AddMorePreview() {
    TesseraTheme(dynamicColor = false) {
        Surface(Modifier.fillMaxSize()) { AddMoreDialog(sample, {}, {}, {}) }
    }
}

// Chosen tiles: habits and sleep as rings, weight wide, blood pressure small.
@TesseraPreviews
@Composable
private fun TodayEditedPreview() =
    App(
        sample.copy(
            data =
                sampleData.copy(
                    prefs =
                        sampleData.prefs.copy(
                            dashboard =
                                listOf(
                                    TileSpec(Dashboard.HABITS, TileSize.Ring),
                                    TileSpec(Metric.Sleep.key, TileSize.Ring),
                                    TileSpec(Metric.Steps.key, TileSize.Small),
                                    TileSpec(Metric.Exercise.key, TileSize.Small),
                                    TileSpec(Metric.Weight.key, TileSize.Wide),
                                    TileSpec(Metric.BloodPressure.key, TileSize.Small),
                                ),
                            hidden = setOf(mood.key),
                        ),
                    workout = ActiveWorkout(WorkoutType.Run, millis(today, 9)),
                ),
        ),
    )

@TesseraPreviews
@Composable
private fun TodayEditingPreview() = App(editing = true)

@TesseraPreviews
@Composable
private fun StepsWeekPreview() {
    TesseraTheme(dynamicColor = false) {
        MetricScreen(Metric.Steps.key, sample, {}, {}, { _, _ -> }, { _, _ -> emptyMap() }, initialSpan = Span.Week)
    }
}

@TesseraPreviews
@Composable
private fun WorkoutsPreview() = App(key = SERIES + Metric.Exercise.key)

@TesseraPreviews
@Composable
private fun WorkoutPreview() {
    TesseraTheme(dynamicColor = false) {
        val start = millis(today, 9)
        WorkoutScreen(
            workout = ActiveWorkout(WorkoutType.Run, start).pause(start + 1_500_000).resume(start + 1_620_000),
            onBack = {},
            onPause = {},
            onResume = {},
            onFinish = {},
            onDiscard = {},
            route = RouteView(points = sampleRoute(start), here = sampleRoute(start).last()),
            now = { start + 2_000_000 },
        )
    }
}

/** A run around a block: about 3.6 km. */
private fun sampleRoute(start: Long): List<RoutePoint> {
    val corners = listOf(51.5000 to -0.1300, 51.5080 to -0.1300, 51.5080 to -0.1150, 51.5000 to -0.1150, 51.5000 to -0.1280)
    return corners.zipWithNext().flatMapIndexed { i, (a, b) ->
        (0 until 10).map { j ->
            val f = j / 10.0
            RoutePoint(
                time = start + (i * 10 + j) * 33_000L,
                latitude = a.first + (b.first - a.first) * f,
                longitude = a.second + (b.second - a.second) * f,
                accuracy = 5f,
            )
        }
    }
}

@TesseraPreviews
@Composable
private fun WorkoutTimerPreview() {
    TesseraTheme(dynamicColor = false) {
        val start = millis(today, 9)
        WorkoutScreen(
            workout = ActiveWorkout(WorkoutType.Yoga, start),
            onBack = {},
            onPause = {},
            onResume = {},
            onFinish = {},
            onDiscard = {},
            now = { start + 1_500_000 },
        )
    }
}

@TesseraPreviews
@Composable
private fun WorkoutNoLocationPreview() {
    TesseraTheme(dynamicColor = false) {
        val start = millis(today, 9)
        WorkoutScreen(
            workout = ActiveWorkout(WorkoutType.Walk, start),
            onBack = {},
            onPause = {},
            onResume = {},
            onFinish = {},
            onDiscard = {},
            route = RouteView(unit = DistanceUnit.Miles, access = RouteAccess.Denied),
            now = { start + 65_000 },
        )
    }
}

@TesseraPreviews
@Composable
private fun LogPreview() {
    TesseraTheme(dynamicColor = false) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLow) { LogList(sample) {} }
    }
}

@TesseraPreviews
@Composable
private fun EntryWorkoutPreview() {
    TesseraTheme(dynamicColor = false) {
        Surface { EntryForm(EntryTarget(Metric.Exercise.key, workoutReadings[1]), sample, {}, {}, { _, _ -> }, {}, now = millis(today, 9)) }
    }
}

// A run recorded with Start: its map, figures, a watch's heart rate and each kilometre.
@TesseraPreviews
@Composable
private fun WorkoutDetailPreview() = SampleRun()

// The same run just after Finish.
@TesseraPreviews
@Composable
private fun WorkoutFinishedPreview() = SampleRun(onDone = {})

@Composable
private fun SampleRun(onDone: (() -> Unit)? = null) {
    TesseraTheme(dynamicColor = false) {
        val start = millis(today.minusDays(1), 7)
        val route = sampleRoute(start).mapIndexed { i, p -> p.copy(altitude = 20.0 + 12 * kotlin.math.sin(i / 6.0)) }
        val end = route.last().time + 30_000
        WorkoutDetailScreen(
            id = "run",
            unit = DistanceUnit.Kilometres,
            source = NoActions,
            onBack = {},
            onEdit = {},
            onDone = onDone,
            detail =
                WorkoutDetail(
                    id = "run",
                    type = WorkoutType.Run,
                    start = start,
                    end = end,
                    offset = 0,
                    recorded = true,
                    route = route,
                    routeState = RouteState.Shown,
                    calories = 312.0,
                    heart = (0..60).map { HeartSample(start + it * (end - start) / 60, 128L + (it % 20) + it / 3) },
                ),
        )
    }
}

// Last week against the week before, and each habit's week.
@TesseraPreviews
@Composable
private fun RecapPreview() = App(key = RECAP + Recaps.lastWeek(today).toEpochDay())

private fun medication(
    id: String,
    name: String,
    start: LocalDate,
    times: List<DoseTime>,
    end: LocalDate? = null,
) = Medication(
    id = id,
    name = name,
    plans = listOf(PlanFrom(start.toEpochDay(), Repeat.Daily, times)),
    courses = listOf(Course(start.toEpochDay(), end?.toEpochDay())),
    created = start.toEpochDay(),
)

/** Mid-December, so the month has every kind of day. */
private val dosesDay = LocalDate.of(2026, 12, 23)

private val sampleMedications: MedicationData by lazy {
    val start = dosesDay.minusDays(17)
    val morning = DoseTime("am", 8 * 60)
    val data =
        MedicationData(
            listOf(
                medication("magnesium", "Magnesium", start, listOf(morning, DoseTime("pm", 20 * 60, 2.0)))
                    .copy(strength = "400 mg", note = "With food", created = start.toEpochDay() + 2),
                medication("d", "Vitamin D", start, listOf(DoseTime("d", 8 * 60))).copy(strength = "1000 IU"),
                medication(
                    "omega",
                    "Omega 3",
                    start,
                    listOf(DoseTime("o", 8 * 60, unit = DoseUnit.Millilitre)),
                ).copy(form = DoseForm.Liquid),
                medication("iron", "Iron", start.minusDays(60), listOf(DoseTime("i", 9 * 60)), end = start.minusDays(30)),
            ),
        )
    (0L..15).fold(data) { filled, back ->
        val day = dosesDay.minusDays(back)

        fun answer(
            data: MedicationData,
            id: String,
            time: String,
            status: DoseStatus,
        ) = data.answer(listOf(DoseKey(id, day.toEpochDay(), time)), status, day.atTime(8, 5), ZoneOffset.ofTotalSeconds(OFFSET))
        when {
            back == 0L -> answer(answer(filled, "d", "d", DoseStatus.Taken), "omega", "o", DoseStatus.Skipped)
            back == 5L -> filled
            back == 9L -> answer(answer(filled, "magnesium", "am", DoseStatus.Skipped), "magnesium", "pm", DoseStatus.Skipped)
            back % 4 == 2L -> answer(filled, "magnesium", "am", DoseStatus.Taken)
            else -> answer(answer(filled, "magnesium", "am", DoseStatus.Taken), "magnesium", "pm", DoseStatus.Taken)
        }
    }
}

private val medicationSample
    get() = HealthState(dosesDay, HealthData(), Units(), ConnectState.Ready, medications = sampleMedications)

@TesseraPreviews
@Composable
private fun TodayMedicationsPreview() = App(medicationSample)

@TesseraPreviews
@Composable
private fun MedicationsPreview() = App(medicationSample.copy(medications = sampleMedications.copy(logs = emptyList())), MEDICATIONS)

@TesseraPreviews
@Composable
private fun MedicationsEmptyPreview() = App(medicationSample.copy(medications = MedicationData()), MEDICATIONS)

@TesseraPreviews
@Composable
private fun MedicationPreview() = App(medicationSample, MEDICATION + "magnesium")

@TesseraPreviews
@Composable
private fun MedicationEditPreview() = App(medicationSample, EDIT_MEDICATION + "magnesium")

@TesseraPreviews
@Composable
private fun MedicationDayPreview() {
    TesseraTheme(dynamicColor = false) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
            DaySheet(sampleMedications.medications.first(), medicationSample, dosesDay.minusDays(2), { _, _ -> }, {})
        }
    }
}

private val criticalSample
    get() =
        medicationSample.copy(
            medications =
                sampleMedications.copy(
                    medications =
                        sampleMedications.medications.map {
                            if (it.id == "magnesium") it.copy(reminder = ReminderLevel.Critical) else it
                        },
                ),
            critical = CriticalProblem.Late,
        )

@TesseraPreviews
@Composable
private fun TodayCriticalPreview() = App(criticalSample)

@TesseraPreviews
@Composable
private fun MedicationCriticalPreview() = App(criticalSample.copy(critical = CriticalProblem.Silenced), MEDICATION + "magnesium")

private val anyTimeSample
    get() =
        medicationSample.copy(
            medications =
                sampleMedications.save(
                    medication(
                        "creatine",
                        "Creatine",
                        dosesDay.minusDays(3),
                        List(2) { DoseTime("c$it", 20 * 60, 5.0, anyTime = true, unit = DoseUnit.Gram) },
                    ).copy(kind = MedicationKind.Supplement, form = DoseForm.Powder),
                ),
        )

@TesseraPreviews
@Composable
private fun MedicationsAnyTimePreview() = App(anyTimeSample, MEDICATIONS)

@TesseraPreviews
@Composable
private fun SupplementEditPreview() = App(anyTimeSample, EDIT_MEDICATION + "creatine")

/** A painkiller taken as needed, and magnesium with a few days left. */
private val neededSample
    get(): HealthState {
        val zone = ZoneOffset.ofTotalSeconds(OFFSET)
        val needed =
            medication("ibuprofen", "Ibuprofen", dosesDay.minusDays(20), listOf(DoseTime("n", 480, 2.0, unit = DoseUnit.Tablet)))
        val asNeeded =
            needed.copy(
                strength = "200 mg",
                form = DoseForm.Tablet,
                plans = listOf(needed.plan.copy(repeat = Repeat.AsNeeded)),
                stock = Stock(48.0, 0, DoseUnit.Tablet),
            )
        val data =
            sampleMedications
                .copy(medications = sampleMedications.medications.map { if (it.id == "magnesium") it.copy(stock = Stock(50.0, 0)) else it })
                .save(asNeeded)
                .take("ibuprofen", dosesDay.minusDays(6).atTime(21, 10), zone)
                .take("ibuprofen", dosesDay.atTime(6, 40), zone)
                .take("ibuprofen", dosesDay.atTime(11, 15), zone)
        return medicationSample.copy(medications = data)
    }

@TesseraPreviews
@Composable
private fun MedicationsNeededPreview() = App(neededSample, MEDICATIONS)

@TesseraPreviews
@Composable
private fun MedicationNeededPreview() = App(neededSample, MEDICATION + "ibuprofen")

@TesseraPreviews
@Composable
private fun MedicationLowPreview() = App(neededSample, MEDICATION + "magnesium")

@TesseraPreviews
@Composable
private fun MedicationNeededEditPreview() = App(neededSample, EDIT_MEDICATION + "ibuprofen")

@TesseraPreviews
@Composable
private fun MedicationNeededDayPreview() {
    TesseraTheme(dynamicColor = false) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
            DaySheet(neededSample.medications.medications.last(), neededSample, dosesDay, { _, _ -> }, {})
        }
    }
}

@TesseraPreviews
@Composable
private fun WidgetSettingsPreview() =
    TesseraTheme(dynamicColor = false) {
        HealthWidgetSettingsScreen(HealthWidgetSettings(hideTakenDoses = true), preview = null, onChange = {}, onClose = {}, onSave = {})
    }
