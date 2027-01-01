package io.github.michaelmassoni.tessera.health.data

import android.content.Context
import android.content.Intent
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.BloodGlucoseRecord
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.BodyTemperatureRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseRoute
import androidx.health.connect.client.records.ExerciseRouteResult
import androidx.health.connect.client.records.ExerciseSegment
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.AggregateGroupByDurationRequest
import androidx.health.connect.client.request.AggregateGroupByPeriodRequest
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.BloodGlucose
import androidx.health.connect.client.units.Length
import androidx.health.connect.client.units.Mass
import androidx.health.connect.client.units.Percentage
import androidx.health.connect.client.units.Pressure
import androidx.health.connect.client.units.Temperature
import io.github.michaelmassoni.tessera.health.engine.Day
import io.github.michaelmassoni.tessera.health.engine.HeartSample
import io.github.michaelmassoni.tessera.health.engine.Kind
import io.github.michaelmassoni.tessera.health.engine.Metric
import io.github.michaelmassoni.tessera.health.engine.Pause
import io.github.michaelmassoni.tessera.health.engine.Reading
import io.github.michaelmassoni.tessera.health.engine.RoutePoint
import io.github.michaelmassoni.tessera.health.engine.RouteState
import io.github.michaelmassoni.tessera.health.engine.Series
import io.github.michaelmassoni.tessera.health.engine.StepInterval
import io.github.michaelmassoni.tessera.health.engine.Summaries
import io.github.michaelmassoni.tessera.health.engine.WorkoutDetail
import io.github.michaelmassoni.tessera.health.engine.WorkoutType
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.Period
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.reflect.KClass

/** Whether Health Connect can be used on this phone. */
enum class Availability { Available, NeedsInstall, Unavailable }

/** A record entered in Health, to write to Health Connect. Values are in Health Connect's units. */
data class Entry(
    val metric: Metric,
    /** When it was measured; for sleep, when it started. */
    val time: Instant,
    /** For sleep, when it ended. */
    val end: Instant? = null,
    val value: Double = 0.0,
    val second: Double? = null,
    /** Set when editing one of Health's own records: the same record is replaced. */
    val clientId: String? = null,
    /** Health Connect's id of the record being edited, so a workout keeps what the sheet doesn't show. */
    val recordId: String? = null,
    /** A workout's type, and its pauses when timed with Start (which marks it recorded, not entered). */
    val workout: WorkoutType? = null,
    val pauses: List<Pause> = emptyList(),
    val timed: Boolean = false,
)

/**
 * Health Connect, Android's on-device health store (docs/health.md). Every call fails quietly when
 * Health Connect isn't there or a permission is missing: the caller sees no data, not a crash.
 */
class Connect(
    private val context: Context,
) {
    fun availability(): Availability =
        when (HealthConnectClient.getSdkStatus(context)) {
            HealthConnectClient.SDK_AVAILABLE -> Availability.Available
            HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> Availability.NeedsInstall
            else -> Availability.Unavailable
        }

    private val client: HealthConnectClient? get() =
        if (availability() == Availability.Available) runCatching { HealthConnectClient.getOrCreate(context) }.getOrNull() else null

    /** Every permission Health asks for: read each metric, write the ones it writes, and older history where offered. */
    fun permissions(): Set<String> {
        val base =
            Metric.entries.flatMap { m ->
                listOfNotNull(
                    HealthPermission.getReadPermission(type(m)),
                    if (m.writable) HealthPermission.getWritePermission(type(m)) else null,
                )
            }
        val history = offers(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_HISTORY)
        // For the widget, which reads today's steps while the app isn't open.
        val background = offers(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND)
        // A walk, run, ride or hike also writes its route and distance (docs/health.md, Routes).
        val routes = listOf(HealthPermission.PERMISSION_WRITE_EXERCISE_ROUTE, HealthPermission.getWritePermission(DistanceRecord::class))
        // A workout's page shows the heart rate a watch recorded during it.
        return (
            base + routes + READ_HEART_RATE +
                listOfNotNull(if (history) READ_HISTORY else null, if (background) READ_IN_BACKGROUND else null)
        ).toSet()
    }

    private fun offers(feature: Int): Boolean =
        runCatching { client?.features?.getFeatureStatus(feature) == HealthConnectFeatures.FEATURE_STATUS_AVAILABLE }.getOrDefault(false)

    suspend fun granted(): Set<String> = runCatching { client?.permissionController?.getGrantedPermissions() }.getOrNull().orEmpty()

    /** Whether Health may read while it isn't in the foreground (the widget). */
    suspend fun readsInBackground(): Boolean = READ_IN_BACKGROUND in granted()

    /** Today's step total (Health Connect's aggregate, so two apps' steps aren't counted twice); null if it can't be read. */
    suspend fun stepsToday(): Long? =
        runCatching {
            val c = client ?: return null
            val today = LocalDate.now()
            c
                .aggregate(
                    AggregateRequest(
                        metrics = setOf(StepsRecord.COUNT_TOTAL),
                        timeRangeFilter = TimeRangeFilter.between(today.atStartOfDay(), today.plusDays(1).atStartOfDay()),
                    ),
                ).get(StepsRecord.COUNT_TOTAL) ?: 0L
        }.getOrNull()

    /** Whether any app has recorded a weight today; false when that can't be read (in the background without permission, say). */
    suspend fun weighedToday(): Boolean =
        runCatching {
            val c = client ?: return false
            val today = LocalDate.now()
            c
                .readRecords(
                    ReadRecordsRequest(
                        WeightRecord::class,
                        TimeRangeFilter.between(today.atStartOfDay(), today.plusDays(1).atStartOfDay()),
                        pageSize = 1,
                    ),
                ).records
                .isNotEmpty()
        }.getOrDefault(false)

    /** The metrics Health may read. */
    suspend fun readable(): Set<Metric> {
        val granted = granted()
        return Metric.entries.filter { HealthPermission.getReadPermission(type(it)) in granted }.toSet()
    }

    suspend fun canWrite(metric: Metric): Boolean = HealthPermission.getWritePermission(type(metric)) in granted()

    /** Whether a workout's route and distance can be written with it. */
    suspend fun canWriteRoutes(): Boolean =
        granted().containsAll(
            listOf(HealthPermission.PERMISSION_WRITE_EXERCISE_ROUTE, HealthPermission.getWritePermission(DistanceRecord::class)),
        )

    /** Whether any app but Health has written steps in the last two weeks (so the phone's counter is off by default). */
    suspend fun othersWriteSteps(): Boolean =
        runCatching {
            val c = client ?: return false
            val now = Instant.now()
            c
                .readRecords(
                    ReadRecordsRequest(StepsRecord::class, TimeRangeFilter.between(now.minusSeconds(14 * 86_400L), now), pageSize = 200),
                ).records
                .any { it.metadata.dataOrigin.packageName != context.packageName }
        }.getOrDefault(false)

    /** The series for each of [metrics], over the last [days] days. */
    suspend fun load(
        metrics: Set<Metric>,
        days: Long = 400,
    ): Map<Metric, Series> {
        val c = client ?: return emptyMap()
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val from = today.minusDays(days)
        return metrics.associateWith { metric ->
            runCatching {
                when (metric.kind) {
                    Kind.Total -> Series(totals(c, metric, from, today))
                    else -> readingsSeries(c, metric, from.atStartOfDay(zone).toInstant())
                }
            }.getOrDefault(Series.Empty)
        }
    }

    /** Daily sums from Health Connect's aggregate, which doesn't count the same steps twice from two apps. */
    private suspend fun totals(
        c: HealthConnectClient,
        metric: Metric,
        from: LocalDate,
        today: LocalDate,
    ): Map<LocalDate, Day> {
        val aggregate =
            when (metric) {
                Metric.Steps -> StepsRecord.COUNT_TOTAL
                Metric.Distance -> DistanceRecord.DISTANCE_TOTAL
                Metric.ActiveCalories -> ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL
                else -> return emptyMap()
            }
        val groups =
            c.aggregateGroupByPeriod(
                AggregateGroupByPeriodRequest(
                    metrics = setOf(aggregate),
                    timeRangeFilter = TimeRangeFilter.between(from.atStartOfDay(), today.plusDays(1).atStartOfDay()),
                    timeRangeSlicer = Period.ofDays(1),
                ),
            )
        return groups
            .mapNotNull { group ->
                val value: Double =
                    when (metric) {
                        Metric.Steps -> group.result[StepsRecord.COUNT_TOTAL]?.toDouble()
                        Metric.Distance -> group.result[DistanceRecord.DISTANCE_TOTAL]?.inMeters
                        Metric.ActiveCalories -> group.result[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]?.inKilocalories
                    } ?: return@mapNotNull null
                group.startTime.toLocalDate() to Day(value)
            }.toMap()
    }

    private suspend fun readingsSeries(
        c: HealthConnectClient,
        metric: Metric,
        from: Instant,
    ): Series {
        val records = mutableListOf<Record>()
        var token: String? = null
        do {
            val response =
                c.readRecords(
                    ReadRecordsRequest(
                        type(metric),
                        TimeRangeFilter.after(from),
                        ascendingOrder = false,
                        pageSize = 1000,
                        pageToken = token,
                    ),
                )
            records += response.records
            token = response.pageToken
        } while (!token.isNullOrEmpty() && records.size < MAX_RECORDS)
        val readings = records.mapNotNull { reading(metric, it) }
        return Series(Summaries.daily(readings, metric.kind), readings)
    }

    private fun reading(
        metric: Metric,
        record: Record,
    ): Reading? {
        val meta = record.metadata
        val ours = meta.dataOrigin.packageName == context.packageName

        fun at(
            time: Instant,
            offset: ZoneOffset?,
            value: Double,
            second: Double? = null,
        ) = Reading(
            id = meta.id,
            start = time.toEpochMilli(),
            end = time.toEpochMilli(),
            offset = (offset ?: ZoneId.systemDefault().rules.getOffset(time)).totalSeconds,
            value = value,
            second = second,
            source = meta.dataOrigin.packageName,
            ours = ours,
            clientId = meta.clientRecordId,
        )
        return when (record) {
            is WeightRecord -> {
                at(record.time, record.zoneOffset, record.weight.inKilograms)
            }

            is BloodPressureRecord -> {
                at(record.time, record.zoneOffset, record.systolic.inMillimetersOfMercury, record.diastolic.inMillimetersOfMercury)
            }

            is RestingHeartRateRecord -> {
                at(record.time, record.zoneOffset, record.beatsPerMinute.toDouble())
            }

            is BodyFatRecord -> {
                at(record.time, record.zoneOffset, record.percentage.value)
            }

            is BloodGlucoseRecord -> {
                at(record.time, record.zoneOffset, record.level.inMillimolesPerLiter)
            }

            is OxygenSaturationRecord -> {
                at(record.time, record.zoneOffset, record.percentage.value)
            }

            is BodyTemperatureRecord -> {
                at(record.time, record.zoneOffset, record.temperature.inCelsius)
            }

            is ExerciseSessionRecord -> {
                Reading(
                    id = meta.id,
                    start = record.startTime.toEpochMilli(),
                    end = record.endTime.toEpochMilli(),
                    offset = (record.endZoneOffset ?: ZoneId.systemDefault().rules.getOffset(record.endTime)).totalSeconds,
                    value = Summaries.hours(record.startTime.toEpochMilli(), record.endTime.toEpochMilli()) - paused(record),
                    source = meta.dataOrigin.packageName,
                    ours = ours,
                    clientId = meta.clientRecordId,
                    workout = workoutType(record.exerciseType),
                    recorded = meta.recordingMethod == Metadata.RECORDING_METHOD_ACTIVELY_RECORDED,
                )
            }

            is SleepSessionRecord -> {
                Reading(
                    id = meta.id,
                    start = record.startTime.toEpochMilli(),
                    end = record.endTime.toEpochMilli(),
                    offset = (record.endZoneOffset ?: ZoneId.systemDefault().rules.getOffset(record.endTime)).totalSeconds,
                    value = Summaries.hours(record.startTime.toEpochMilli(), record.endTime.toEpochMilli()),
                    source = meta.dataOrigin.packageName,
                    ours = ours,
                    clientId = meta.clientRecordId,
                )
            }

            else -> {
                null
            }
        }
    }

    /** Writes [entry] (replacing Health's own record with the same id). @return its id in Health Connect, or null if it couldn't. */
    suspend fun save(
        entry: Entry,
        route: List<RoutePoint> = emptyList(),
        metres: Double = 0.0,
    ): String? =
        runCatching {
            val c = client ?: return null
            // A workout's route goes with its session, and its distance as a record of its own,
            // where Health Connect allows them (docs/health.md, Routes).
            // An edited workout keeps how it was recorded, its pauses and its route (the sheet shows
            // only its type and times).
            val previous =
                entry.recordId?.takeIf { entry.metric == Metric.Exercise }?.let { rid ->
                    runCatching { c.readRecord(ExerciseSessionRecord::class, rid).record }.getOrNull()
                }
            val keptRoute =
                route.ifEmpty {
                    (previous?.exerciseRouteResult as? ExerciseRouteResult.Data)?.exerciseRoute?.let(::routePoints).orEmpty()
                }
            val granted = if (keptRoute.isEmpty()) emptySet() else granted()
            val timed = entry.timed || previous?.metadata?.recordingMethod == Metadata.RECORDING_METHOD_ACTIVELY_RECORDED
            val id = entry.clientId ?: "${entry.metric.name.lowercase()}-${java.util.UUID.randomUUID()}"
            // A higher version replaces the record with the same client id.
            val meta =
                if (timed) {
                    Metadata.activelyRecorded(
                        Device(type = Device.TYPE_PHONE),
                        clientRecordId = id,
                        clientRecordVersion = System.currentTimeMillis(),
                    )
                } else {
                    Metadata.manualEntry(clientRecordId = id, clientRecordVersion = System.currentTimeMillis())
                }
            val time = entry.time
            val offset = ZoneId.systemDefault().rules.getOffset(time)
            val record: Record =
                when (entry.metric) {
                    Metric.Weight -> {
                        WeightRecord(time, offset, Mass.kilograms(entry.value), meta)
                    }

                    Metric.BloodPressure -> {
                        BloodPressureRecord(
                            time = time,
                            zoneOffset = offset,
                            metadata = meta,
                            systolic = Pressure.millimetersOfMercury(entry.value),
                            diastolic = Pressure.millimetersOfMercury(entry.second ?: 0.0),
                        )
                    }

                    Metric.RestingHeartRate -> {
                        RestingHeartRateRecord(time, offset, entry.value.toLong(), meta)
                    }

                    Metric.BodyFat -> {
                        BodyFatRecord(time, offset, Percentage(entry.value), meta)
                    }

                    Metric.BloodGlucose -> {
                        BloodGlucoseRecord(
                            time = time,
                            zoneOffset = offset,
                            metadata = meta,
                            level = BloodGlucose.millimolesPerLiter(entry.value),
                        )
                    }

                    Metric.OxygenSaturation -> {
                        OxygenSaturationRecord(time, offset, Percentage(entry.value), meta)
                    }

                    Metric.BodyTemperature -> {
                        BodyTemperatureRecord(
                            time = time,
                            zoneOffset = offset,
                            metadata = meta,
                            temperature = Temperature.celsius(entry.value),
                        )
                    }

                    Metric.Sleep -> {
                        val end = entry.end ?: return null
                        SleepSessionRecord(
                            startTime = time,
                            startZoneOffset = offset,
                            endTime = end,
                            endZoneOffset = ZoneId.systemDefault().rules.getOffset(end),
                            metadata = meta,
                        )
                    }

                    Metric.Exercise -> {
                        val end = entry.end ?: return null
                        ExerciseSessionRecord(
                            startTime = time,
                            startZoneOffset = offset,
                            endTime = end,
                            endZoneOffset = ZoneId.systemDefault().rules.getOffset(end),
                            metadata = meta,
                            exerciseType = exerciseType(entry.workout ?: WorkoutType.Other),
                            exerciseRoute = exerciseRoute(keptRoute, time, end, granted),
                            segments =
                                if (entry.pauses.isEmpty() && previous != null) {
                                    // Only those still inside the new times.
                                    previous.segments.filter { it.startTime >= time && it.endTime <= end }
                                } else {
                                    entry.pauses.mapNotNull { p ->
                                        val pe = p.end ?: return@mapNotNull null
                                        ExerciseSegment(
                                            Instant.ofEpochMilli(p.start),
                                            Instant.ofEpochMilli(pe),
                                            ExerciseSegment.EXERCISE_SEGMENT_TYPE_PAUSE,
                                        )
                                    }
                                },
                        )
                    }

                    else -> {
                        return null
                    }
                }
            c
                .insertRecords(listOf(record) + listOfNotNull(distanceRecord(entry, id, metres, granted)))
                .recordIdsList
                .first()
        }.getOrNull()

    /** The route inside the session's time, or null without the route permission or any fixes. */
    private fun exerciseRoute(
        route: List<RoutePoint>,
        start: Instant,
        end: Instant,
        granted: Set<String>,
    ): ExerciseRoute? {
        if (HealthPermission.PERMISSION_WRITE_EXERCISE_ROUTE !in granted) return null
        val inside = route.filter { it.time >= start.toEpochMilli() && it.time < end.toEpochMilli() }
        if (inside.isEmpty()) return null
        return ExerciseRoute(
            inside.map {
                ExerciseRoute.Location(
                    time = Instant.ofEpochMilli(it.time),
                    latitude = it.latitude,
                    longitude = it.longitude,
                    horizontalAccuracy = it.accuracy?.let { a -> Length.meters(a.toDouble()) },
                    altitude = it.altitude?.let { a -> Length.meters(a) },
                )
            },
        )
    }

    /** The workout's distance, with an id from the session's, so saving again replaces it and deleting the session deletes it. */
    private fun distanceRecord(
        entry: Entry,
        sessionId: String,
        metres: Double,
        granted: Set<String>,
    ): DistanceRecord? {
        val end = entry.end ?: return null
        if (metres <= 0 || HealthPermission.getWritePermission(DistanceRecord::class) !in granted) return null
        return DistanceRecord(
            startTime = entry.time,
            startZoneOffset = ZoneId.systemDefault().rules.getOffset(entry.time),
            endTime = end,
            endZoneOffset = ZoneId.systemDefault().rules.getOffset(end),
            distance = Length.meters(metres),
            metadata =
                Metadata.activelyRecorded(
                    Device(type = Device.TYPE_PHONE),
                    clientRecordId = "distance-$sessionId",
                    clientRecordVersion = System.currentTimeMillis(),
                ),
        )
    }

    /** Deletes Health's own record. */
    suspend fun delete(
        metric: Metric,
        clientId: String,
    ): Boolean =
        runCatching {
            val c = client ?: return false
            c.deleteRecords(type(metric), recordIdsList = emptyList(), clientRecordIdsList = listOf(clientId))
            // A recorded walk, run, ride or hike's distance goes with it.
            if (metric == Metric.Exercise) {
                val _ =
                    runCatching {
                        c.deleteRecords(
                            DistanceRecord::class,
                            recordIdsList = emptyList(),
                            clientRecordIdsList = listOf("distance-$clientId"),
                        )
                    }
            }
            true
        }.getOrDefault(false)

    /** Writes steps the phone counted. The id makes a retry of the same interval replace, not add. */
    suspend fun writeSteps(interval: StepInterval): Boolean =
        runCatching {
            val c = client ?: return false
            val start = Instant.ofEpochMilli(interval.start)
            val end = Instant.ofEpochMilli(interval.end)
            val rules = ZoneId.systemDefault().rules
            val meta =
                Metadata.autoRecorded(
                    device = Device(type = Device.TYPE_PHONE),
                    clientRecordId = "steps-${interval.start}",
                    clientRecordVersion = interval.end,
                )
            c.insertRecords(listOf(StepsRecord(start, rules.getOffset(start), end, rules.getOffset(end), interval.steps, meta)))
            true
        }.getOrDefault(false)

    /**
     * A day of [metric] (a total) as hourly sums, by hour of the day; empty when it can't be read.
     * Read when the Day span is shown, not with the rest.
     */
    suspend fun hourly(
        metric: Metric,
        date: LocalDate,
    ): Map<Int, Double> =
        runCatching {
            val c = client ?: return emptyMap()
            val aggregate =
                when (metric) {
                    Metric.Steps -> StepsRecord.COUNT_TOTAL
                    Metric.Distance -> DistanceRecord.DISTANCE_TOTAL
                    Metric.ActiveCalories -> ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL
                    else -> return emptyMap()
                }
            c
                .aggregateGroupByDuration(
                    AggregateGroupByDurationRequest(
                        metrics = setOf(aggregate),
                        timeRangeFilter = TimeRangeFilter.between(date.atStartOfDay(), date.plusDays(1).atStartOfDay()),
                        timeRangeSlicer = Duration.ofHours(1),
                    ),
                ).mapNotNull { group ->
                    val value =
                        when (metric) {
                            Metric.Steps -> group.result[StepsRecord.COUNT_TOTAL]?.toDouble()
                            Metric.Distance -> group.result[DistanceRecord.DISTANCE_TOTAL]?.inMeters
                            else -> group.result[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]?.inKilocalories
                        } ?: return@mapNotNull null
                    group.startTime.atZone(group.zoneOffset).hour to value
                }.toMap()
        }.getOrDefault(emptyMap())

    /**
     * A workout's page (docs/health.md, Workout page): the session, its route (or that another app's
     * route needs Health Connect's consent), and the distance, calories and heart rate recorded
     * while it ran. Null if it can't be read.
     */
    suspend fun workoutDetail(id: String): WorkoutDetail? =
        runCatching {
            val c = client ?: return null
            val response = c.readRecord(ExerciseSessionRecord::class, id)
            val record = response.record
            val meta = record.metadata
            val range = TimeRangeFilter.between(record.startTime, record.endTime)
            val granted = granted()
            val route = record.exerciseRouteResult
            val heartAllowed = READ_HEART_RATE in granted
            val heart =
                if (heartAllowed) {
                    c
                        .readRecords(ReadRecordsRequest(HeartRateRecord::class, range, pageSize = 1000))
                        .records
                        .flatMap { r -> r.samples.map { HeartSample(it.time.toEpochMilli(), it.beatsPerMinute) } }
                        .sortedBy { it.time }
                } else {
                    emptyList()
                }

            // Each total only where Health may read it: one missing permission fails the whole aggregate.
            suspend fun <T : Any> total(
                metric: Metric,
                aggregate: androidx.health.connect.client.aggregate.AggregateMetric<T>,
            ): T? =
                if (HealthPermission.getReadPermission(type(metric)) in granted) {
                    runCatching { c.aggregate(AggregateRequest(setOf(aggregate), range))[aggregate] }.getOrNull()
                } else {
                    null
                }
            WorkoutDetail(
                id = meta.id,
                type = workoutType(record.exerciseType),
                start = record.startTime.toEpochMilli(),
                end = record.endTime.toEpochMilli(),
                offset = (record.endZoneOffset ?: ZoneId.systemDefault().rules.getOffset(record.endTime)).totalSeconds,
                pauses =
                    record.segments
                        .filter {
                            it.segmentType == ExerciseSegment.EXERCISE_SEGMENT_TYPE_PAUSE ||
                                it.segmentType == ExerciseSegment.EXERCISE_SEGMENT_TYPE_REST
                        }.map { Pause(it.startTime.toEpochMilli(), it.endTime.toEpochMilli()) },
                title = record.title,
                source = meta.dataOrigin.packageName,
                ours = meta.dataOrigin.packageName == context.packageName,
                clientId = meta.clientRecordId,
                recorded = meta.recordingMethod == Metadata.RECORDING_METHOD_ACTIVELY_RECORDED,
                route = (route as? ExerciseRouteResult.Data)?.exerciseRoute?.let(::routePoints).orEmpty(),
                routeState =
                    when (route) {
                        is ExerciseRouteResult.Data -> RouteState.Shown
                        is ExerciseRouteResult.ConsentRequired -> RouteState.NeedsConsent
                        else -> RouteState.None
                    },
                recordedMetres = total(Metric.Distance, DistanceRecord.DISTANCE_TOTAL)?.inMeters,
                calories = total(Metric.ActiveCalories, ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL)?.inKilocalories,
                heart = heart,
                heartAllowed = heartAllowed,
            )
        }.getOrNull()

    /** Hours a session spent paused, so a workout counts the time moving. */
    private fun paused(record: ExerciseSessionRecord): Double =
        record.segments
            .filter {
                it.segmentType == ExerciseSegment.EXERCISE_SEGMENT_TYPE_PAUSE ||
                    it.segmentType == ExerciseSegment.EXERCISE_SEGMENT_TYPE_REST
            }.sumOf { Summaries.hours(it.startTime.toEpochMilli(), it.endTime.toEpochMilli()) }

    /** Health Connect's own settings (data, permissions and its export). */
    fun settingsIntent(): Intent = Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS)

    companion object {
        const val READ_HISTORY = "android.permission.health.READ_HEALTH_DATA_HISTORY"
        const val READ_IN_BACKGROUND = "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND"

        /** A year of readings is far below this; it stops a runaway source filling memory. */
        private const val MAX_RECORDS = 20_000

        /** Health Connect's route as Health's points. */
        fun routePoints(route: ExerciseRoute): List<RoutePoint> =
            route.route.map {
                RoutePoint(
                    it.time.toEpochMilli(),
                    it.latitude,
                    it.longitude,
                    it.horizontalAccuracy?.inMeters?.toFloat(),
                    it.altitude?.inMeters,
                )
            }

        /** Reading heart rate, for a workout's page. */
        val READ_HEART_RATE: String = HealthPermission.getReadPermission(HeartRateRecord::class)

        fun exerciseType(type: WorkoutType): Int =
            when (type) {
                WorkoutType.Walk -> ExerciseSessionRecord.EXERCISE_TYPE_WALKING
                WorkoutType.Run -> ExerciseSessionRecord.EXERCISE_TYPE_RUNNING
                WorkoutType.Cycle -> ExerciseSessionRecord.EXERCISE_TYPE_BIKING
                WorkoutType.Strength -> ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING
                WorkoutType.Hike -> ExerciseSessionRecord.EXERCISE_TYPE_HIKING
                WorkoutType.Swim -> ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_OPEN_WATER
                WorkoutType.Yoga -> ExerciseSessionRecord.EXERCISE_TYPE_YOGA
                WorkoutType.Other -> ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT
            }

        /** Health Connect's type as one of Start's; anything else is Other. */
        fun workoutType(type: Int): WorkoutType =
            when (type) {
                ExerciseSessionRecord.EXERCISE_TYPE_WALKING -> WorkoutType.Walk

                ExerciseSessionRecord.EXERCISE_TYPE_RUNNING, ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL -> WorkoutType.Run

                ExerciseSessionRecord.EXERCISE_TYPE_BIKING, ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY -> WorkoutType.Cycle

                ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING,
                ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING,
                -> WorkoutType.Strength

                ExerciseSessionRecord.EXERCISE_TYPE_HIKING -> WorkoutType.Hike

                ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_OPEN_WATER,
                ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL,
                -> WorkoutType.Swim

                ExerciseSessionRecord.EXERCISE_TYPE_YOGA -> WorkoutType.Yoga

                else -> WorkoutType.Other
            }

        fun type(metric: Metric): KClass<out Record> =
            when (metric) {
                Metric.Steps -> StepsRecord::class
                Metric.Sleep -> SleepSessionRecord::class
                Metric.RestingHeartRate -> RestingHeartRateRecord::class
                Metric.Weight -> WeightRecord::class
                Metric.BloodPressure -> BloodPressureRecord::class
                Metric.BodyFat -> BodyFatRecord::class
                Metric.BloodGlucose -> BloodGlucoseRecord::class
                Metric.OxygenSaturation -> OxygenSaturationRecord::class
                Metric.BodyTemperature -> BodyTemperatureRecord::class
                Metric.Distance -> DistanceRecord::class
                Metric.ActiveCalories -> ActiveCaloriesBurnedRecord::class
                Metric.Exercise -> ExerciseSessionRecord::class
            }
    }
}
