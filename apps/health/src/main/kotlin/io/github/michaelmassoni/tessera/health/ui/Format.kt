package io.github.michaelmassoni.tessera.health.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.michaelmassoni.tessera.health.R
import io.github.michaelmassoni.tessera.health.engine.CustomType
import io.github.michaelmassoni.tessera.health.engine.DistanceUnit
import io.github.michaelmassoni.tessera.health.engine.GlucoseUnit
import io.github.michaelmassoni.tessera.health.engine.Kind
import io.github.michaelmassoni.tessera.health.engine.Metric
import io.github.michaelmassoni.tessera.health.engine.Schedule
import io.github.michaelmassoni.tessera.health.engine.TemperatureUnit
import io.github.michaelmassoni.tessera.health.engine.Units
import io.github.michaelmassoni.tessera.health.engine.WeightUnit
import io.github.michaelmassoni.tessera.health.engine.WorkoutType
import java.text.NumberFormat
import java.time.DayOfWeek
import java.time.format.TextStyle
import kotlin.math.roundToLong
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** A number with [decimals] places, grouped for the locale ("8,240", "72.4"). */
fun number(
    value: Double,
    decimals: Int,
): String =
    NumberFormat
        .getNumberInstance()
        .apply {
            minimumFractionDigits = decimals
            maximumFractionDigits = decimals
        }.format(value)

@Composable
@ReadOnlyComposable
fun metricName(metric: Metric): String =
    stringResource(
        when (metric) {
            Metric.Steps -> R.string.metric_steps
            Metric.Sleep -> R.string.metric_sleep
            Metric.RestingHeartRate -> R.string.metric_resting_heart_rate
            Metric.Weight -> R.string.metric_weight
            Metric.BloodPressure -> R.string.metric_blood_pressure
            Metric.BodyFat -> R.string.metric_body_fat
            Metric.BloodGlucose -> R.string.metric_blood_glucose
            Metric.OxygenSaturation -> R.string.metric_oxygen
            Metric.BodyTemperature -> R.string.metric_temperature
            Metric.Distance -> R.string.metric_distance
            Metric.ActiveCalories -> R.string.metric_active_calories
            Metric.Exercise -> R.string.metric_exercise
        },
    )

@DrawableRes
fun metricIcon(metric: Metric): Int =
    when (metric) {
        Metric.Steps -> R.drawable.ic_directions_walk
        Metric.Sleep -> DesignR.drawable.ic_bedtime
        Metric.RestingHeartRate -> DesignR.drawable.ic_favorite
        Metric.Weight -> R.drawable.ic_scale
        Metric.BloodPressure -> DesignR.drawable.ic_speed
        Metric.BodyFat -> DesignR.drawable.ic_straighten
        Metric.BloodGlucose -> R.drawable.ic_water_drop
        Metric.OxygenSaturation -> R.drawable.ic_water_drop
        Metric.BodyTemperature -> R.drawable.ic_thermometer
        Metric.Distance -> DesignR.drawable.ic_location_on
        Metric.ActiveCalories -> DesignR.drawable.ic_flash_on
        Metric.Exercise -> DesignR.drawable.ic_timer
    }

/** The unit shown after a value ("kg", "mmHg"); empty for steps, whose count reads on its own. */
@Composable
@ReadOnlyComposable
fun unitLabel(
    metric: Metric,
    units: Units,
): String =
    when (metric) {
        Metric.Steps -> ""
        Metric.Sleep -> stringResource(R.string.unit_hours)
        Metric.RestingHeartRate -> stringResource(R.string.unit_bpm)
        Metric.Weight -> stringResource(if (units.weight == WeightUnit.Kilograms) R.string.unit_kg else R.string.unit_lb)
        Metric.BloodPressure -> stringResource(R.string.unit_mmhg)
        Metric.BodyFat, Metric.OxygenSaturation -> "%"
        Metric.BloodGlucose -> stringResource(if (units.glucose == GlucoseUnit.MmolPerLitre) R.string.unit_mmol else R.string.unit_mg_dl)
        Metric.BodyTemperature -> if (units.temperature == TemperatureUnit.Celsius) "°C" else "°F"
        Metric.Distance -> stringResource(if (units.distance == DistanceUnit.Kilometres) R.string.unit_km else R.string.unit_mi)
        Metric.ActiveCalories -> stringResource(R.string.unit_kcal)
        Metric.Exercise -> stringResource(R.string.unit_hours)
    }

/** A value in Health Connect's units, shown in the user's: "72.4 kg", "120/80 mmHg", "7 h 25 min", "8,240 steps". */
@Composable
@ReadOnlyComposable
fun formatValue(
    metric: Metric,
    units: Units,
    value: Double,
    second: Double? = null,
): String {
    if (metric.kind == Kind.Duration) return formatHours(value)
    if (metric == Metric.Steps) {
        val steps = value.roundToLong()
        return pluralStringResource(R.plurals.steps, steps.coerceIn(0, Int.MAX_VALUE.toLong()).toInt(), number(steps.toDouble(), 0))
    }
    val shown = number(units.show(metric, value), units.decimals(metric))
    val text = if (second != null) shown + "/" + number(second, 0) else shown
    val unit = unitLabel(metric, units)
    return when {
        unit.isEmpty() -> text
        unit == "%" || unit.startsWith("°") -> text + unit
        else -> "$text $unit"
    }
}

/** Hours as "7 h 25 min". */
@Composable
@ReadOnlyComposable
fun formatHours(hours: Double): String {
    val minutes = (hours * 60).roundToLong()
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h == 0L -> stringResource(R.string.duration_minutes, m)
        m == 0L -> stringResource(R.string.duration_hours, h)
        else -> stringResource(R.string.duration_hours_minutes, h, m)
    }
}

/** A custom measurement's value: "4 of 5" on a scale, else the number and its unit. */
@Composable
@ReadOnlyComposable
fun formatCustom(
    type: CustomType,
    value: Double,
): String =
    if (type.scale) {
        stringResource(R.string.scale_value, value.roundToLong())
    } else {
        val text = number(value, type.decimals)
        if (type.unit.isBlank()) text else "$text ${type.unit}"
    }

@Composable
@ReadOnlyComposable
fun scheduleText(schedule: Schedule): String {
    val locale = LocalConfiguration.current.locales[0]
    return when (schedule) {
        Schedule.Daily -> {
            stringResource(R.string.schedule_daily)
        }

        is Schedule.Weekdays -> {
            schedule.days.sorted().joinToString(", ") { DayOfWeek.of(it).getDisplayName(TextStyle.SHORT, locale) }
        }

        is Schedule.PerWeek -> {
            pluralStringResource(R.plurals.schedule_per_week, schedule.times, schedule.times)
        }
    }
}

@StringRes
fun workoutNameRes(type: WorkoutType): Int =
    when (type) {
        WorkoutType.Walk -> R.string.workout_walk
        WorkoutType.Run -> R.string.workout_run
        WorkoutType.Cycle -> R.string.workout_cycle
        WorkoutType.Strength -> R.string.workout_strength
        WorkoutType.Hike -> R.string.workout_hike
        WorkoutType.Swim -> R.string.workout_swim
        WorkoutType.Yoga -> R.string.workout_yoga
        WorkoutType.Other -> R.string.workout_other
    }

@Composable
@ReadOnlyComposable
fun workoutName(type: WorkoutType): String = stringResource(workoutNameRes(type))

fun workoutName(
    context: android.content.Context,
    type: WorkoutType,
): String = context.getString(workoutNameRes(type))

@DrawableRes
fun workoutIcon(type: WorkoutType): Int =
    when (type) {
        WorkoutType.Walk, WorkoutType.Hike -> R.drawable.ic_directions_walk
        WorkoutType.Run -> R.drawable.ic_directions_run
        WorkoutType.Swim -> R.drawable.ic_water_drop
        WorkoutType.Cycle -> DesignR.drawable.ic_speed
        WorkoutType.Yoga -> DesignR.drawable.ic_favorite
        WorkoutType.Strength, WorkoutType.Other -> R.drawable.ic_fitness_center
    }

/** Distance so far in the user's unit, two places ("1.24"). */
fun routeDistance(
    metres: Double,
    unit: DistanceUnit,
): String =
    number(
        metres /
            io.github.michaelmassoni.tessera.health.engine.Routes
                .metresPer(unit),
        2,
    )

/** "1.24 km" or "0.77 mi", for the notification. */
fun distanceWithUnit(
    context: android.content.Context,
    metres: Double,
    unit: DistanceUnit,
): String =
    context.getString(
        if (unit == DistanceUnit.Miles) R.string.route_distance_mi else R.string.route_distance_km,
        routeDistance(metres, unit),
    )

/** An app's name from its package, for where a record came from; the package if it isn't installed. */
fun appLabel(
    context: android.content.Context,
    pkg: String,
): String =
    runCatching {
        val pm = context.packageManager
        val info =
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                pm.getApplicationInfo(
                    pkg,
                    android.content.pm.PackageManager.ApplicationInfoFlags
                        .of(0),
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getApplicationInfo(pkg, 0)
            }
        pm.getApplicationLabel(info).toString()
    }.getOrDefault(pkg)
