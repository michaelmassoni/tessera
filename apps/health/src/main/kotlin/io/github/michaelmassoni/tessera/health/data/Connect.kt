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
import androidx.health.connect.client.records.ExerciseSegment
import androidx.health.connect.client.records.ExerciseSessionRecord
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
import androidx.health.connect.client.units.Mass
import androidx.health.connect.client.units.Percentage
import androidx.health.connect.client.units.Pressure
import androidx.health.connect.client.units.Temperature
import io.github.michaelmassoni.tessera.health.engine.Day
import io.github.michaelmassoni.tessera.health.engine.Kind
import io.github.michaelmassoni.tessera.health.engine.Metric
import io.github.michaelmassoni.tessera.health.engine.Pause
import io.github.michaelmassoni.tessera.health.engine.Reading
import io.github.michaelmassoni.tessera.health.engine.Series
import io.github.michaelmassoni.tessera.health.engine.StepInterval
import io.github.michaelmassoni.tessera.health.engine.Summaries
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
        return (base + listOfNotNull(if (history) READ_HISTORY else null, if (background) READ_IN_BACKGROUND else null)).toSet()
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

    /** The metrics Health may read. */
    suspend fun readable(): Set<Metric> {
        val granted = granted()
        return Metric.entries.filter { HealthPermission.getReadPermission(type(it)) in granted }.toSet()
    }

    suspend fun canWrite(metric: Metric): Boolean = HealthPermission.getWritePermission(type(metric)) in granted()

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

    /** Writes [entry] (replacing Health's own record with the same id). @return false if it couldn't. */
    suspend fun save(entry: Entry): Boolean =
        runCatching {
            val c = client ?: return false
            val id = entry.clientId ?: "${entry.metric.name.lowercase()}-${java.util.UUID.randomUUID()}"
            // A higher version replaces the record with the same client id.
            val meta =
                if (entry.timed) {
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
                        val end = entry.end ?: return false
                        SleepSessionRecord(
                            startTime = time,
                            startZoneOffset = offset,
                            endTime = end,
                            endZoneOffset = ZoneId.systemDefault().rules.getOffset(end),
                            metadata = meta,
                        )
                    }

                    Metric.Exercise -> {
                        val end = entry.end ?: return false
                        ExerciseSessionRecord(
                            startTime = time,
                            startZoneOffset = offset,
                            endTime = end,
                            endZoneOffset = ZoneId.systemDefault().rules.getOffset(end),
                            metadata = meta,
                            exerciseType = exerciseType(entry.workout ?: WorkoutType.Other),
                            segments =
                                entry.pauses.mapNotNull { p ->
                                    val pe = p.end ?: return@mapNotNull null
                                    ExerciseSegment(
                                        Instant.ofEpochMilli(p.start),
                                        Instant.ofEpochMilli(pe),
                                        ExerciseSegment.EXERCISE_SEGMENT_TYPE_PAUSE,
                                    )
                                },
                        )
                    }

                    else -> {
                        return false
                    }
                }
            c.insertRecords(listOf(record))
            true
        }.getOrDefault(false)

    /** Deletes Health's own record. */
    suspend fun delete(
        metric: Metric,
        clientId: String,
    ): Boolean =
        runCatching {
            val c = client ?: return false
            c.deleteRecords(type(metric), recordIdsList = emptyList(), clientRecordIdsList = listOf(clientId))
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
