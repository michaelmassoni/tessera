package io.github.michaelmassoni.tessera.health.engine

import kotlinx.serialization.Serializable

/** How a metric's records add up over a day. */
enum class Kind {
    /** Counted over the day (steps): the day's value is the sum. */
    Total,

    /** Measured now and then (weight): the day's value is the average, with its range. */
    Reading,

    /** Sessions (sleep, workouts): hours, counted on the day the session ends. */
    Duration,
}

/**
 * A Health Connect record type Health shows. Values are kept in the units Health Connect uses
 * (kilograms, degrees Celsius, mmol/L, metres, hours for sleep) and converted only for display.
 */
enum class Metric(
    val kind: Kind,
    /** Whether Health writes it: entered by hand, or (steps) counted by the phone. */
    val writable: Boolean,
    /** Two values per record (blood pressure: systolic over diastolic). */
    val paired: Boolean = false,
) {
    Steps(Kind.Total, writable = true),
    Sleep(Kind.Duration, writable = true),
    RestingHeartRate(Kind.Reading, writable = true),
    Weight(Kind.Reading, writable = true),
    BloodPressure(Kind.Reading, writable = true, paired = true),
    BodyFat(Kind.Reading, writable = true),
    BloodGlucose(Kind.Reading, writable = true),
    OxygenSaturation(Kind.Reading, writable = true),
    BodyTemperature(Kind.Reading, writable = true),
    Distance(Kind.Total, writable = false),
    ActiveCalories(Kind.Total, writable = false),
    Exercise(Kind.Duration, writable = true),
    ;

    /** The key a series is stored under, shared with custom measurements' "custom:<id>". */
    val key: String get() = name

    companion object {
        fun ofKey(key: String): Metric? = entries.firstOrNull { it.name == key }

        /** What the Add menu offers, in order. */
        val enterable =
            listOf(Weight, BloodPressure, Sleep, Exercise, RestingHeartRate, BodyFat, BloodGlucose, OxygenSaturation, BodyTemperature)
    }
}

/** A measurement Health Connect has no type for (mood, energy, pain): kept in Health's own file. */
@Serializable
data class CustomType(
    val id: String,
    val name: String,
    /** Shown after the value ("cups"); empty for none. Ignored for a scale. */
    val unit: String = "",
    /** A 1 to 5 scale instead of a number. */
    val scale: Boolean = false,
    val decimals: Int = 0,
) {
    val key: String get() = KEY_PREFIX + id

    companion object {
        const val KEY_PREFIX = "custom:"
    }
}

/** A custom measurement's entry. */
@Serializable
data class CustomEntry(
    val id: String,
    val typeId: String,
    /** Epoch milliseconds. */
    val time: Long,
    /** The zone offset in seconds when it was entered, so its day doesn't move when travelling. */
    val offset: Int,
    val value: Double,
)

/**
 * One record of a metric, whichever app wrote it. [start] equals [end] for readings. [value] is in
 * Health Connect's units ([second] is diastolic blood pressure).
 */
data class Reading(
    val id: String,
    val start: Long,
    val end: Long,
    /** Zone offset in seconds at [end]. */
    val offset: Int,
    val value: Double,
    val second: Double? = null,
    /** The package that wrote it; empty for Health's own custom measurements. */
    val source: String = "",
    /** Written by Health, so it can be edited and deleted here. */
    val ours: Boolean = true,
    /** Health's own id for it (Health Connect's client record id), when [ours]. */
    val clientId: String? = null,
    /** A workout's type (exercise sessions only). */
    val workout: WorkoutType? = null,
    /** Recorded as it happened (Start, a watch), not entered afterwards. */
    val recorded: Boolean = false,
)
