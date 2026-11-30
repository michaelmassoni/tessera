package io.github.michaelmassoni.tessera.health.engine

import kotlinx.serialization.Serializable

@Serializable
enum class WeightUnit { Kilograms, Pounds }

@Serializable
enum class TemperatureUnit { Celsius, Fahrenheit }

@Serializable
enum class GlucoseUnit { MmolPerLitre, MgPerDecilitre }

@Serializable
enum class DistanceUnit { Kilometres, Miles }

/** The units values are shown and entered in. Health Connect's own are SI. */
@Serializable
data class Units(
    val weight: WeightUnit = WeightUnit.Kilograms,
    val temperature: TemperatureUnit = TemperatureUnit.Celsius,
    val glucose: GlucoseUnit = GlucoseUnit.MmolPerLitre,
    val distance: DistanceUnit = DistanceUnit.Kilometres,
) {
    /** From Health Connect's units to the user's. */
    fun show(
        metric: Metric,
        value: Double,
    ): Double =
        when (metric) {
            Metric.Weight -> if (weight == WeightUnit.Pounds) value / KG_PER_LB else value
            Metric.BodyTemperature -> if (temperature == TemperatureUnit.Fahrenheit) value * 9 / 5 + 32 else value
            Metric.BloodGlucose -> if (glucose == GlucoseUnit.MgPerDecilitre) value * MG_PER_MMOL else value
            Metric.Distance -> if (distance == DistanceUnit.Miles) value / M_PER_MILE else value / 1000
            else -> value
        }

    /** From the user's units back to Health Connect's. */
    fun store(
        metric: Metric,
        value: Double,
    ): Double =
        when (metric) {
            Metric.Weight -> if (weight == WeightUnit.Pounds) value * KG_PER_LB else value
            Metric.BodyTemperature -> if (temperature == TemperatureUnit.Fahrenheit) (value - 32) * 5 / 9 else value
            Metric.BloodGlucose -> if (glucose == GlucoseUnit.MgPerDecilitre) value / MG_PER_MMOL else value
            Metric.Distance -> if (distance == DistanceUnit.Miles) value * M_PER_MILE else value * 1000
            else -> value
        }

    /** Decimal places shown for [metric] in these units. */
    fun decimals(metric: Metric): Int =
        when (metric) {
            Metric.Weight, Metric.BodyFat, Metric.BodyTemperature, Metric.Sleep -> 1
            Metric.Distance -> 2
            Metric.BloodGlucose -> if (glucose == GlucoseUnit.MmolPerLitre) 1 else 0
            else -> 0
        }

    /** Whether a value the user entered is plausible, in their units. */
    fun plausible(
        metric: Metric,
        value: Double,
    ): Boolean {
        val stored = store(metric, value)
        return when (metric) {
            Metric.Weight -> stored in 1.0..1000.0
            Metric.BodyFat, Metric.OxygenSaturation -> stored in 0.0..100.0
            Metric.BloodGlucose -> stored in 0.0..50.0
            Metric.BodyTemperature -> stored in 0.0..100.0
            Metric.RestingHeartRate -> stored in 1.0..300.0
            Metric.BloodPressure -> stored in 20.0..300.0
            else -> stored >= 0
        }
    }

    companion object {
        const val KG_PER_LB = 0.45359237
        const val MG_PER_MMOL = 18.016
        const val M_PER_MILE = 1609.344

        /** Imperial weights and Fahrenheit in the US, Liberia and Myanmar; pounds also in the UK; mg/dL in the US. */
        fun forCountry(country: String): Units {
            val us = country in setOf("US", "LR", "MM")
            return Units(
                weight = if (us || country == "GB") WeightUnit.Pounds else WeightUnit.Kilograms,
                temperature = if (us) TemperatureUnit.Fahrenheit else TemperatureUnit.Celsius,
                glucose = if (us) GlucoseUnit.MgPerDecilitre else GlucoseUnit.MmolPerLitre,
                distance = if (us || country == "GB") DistanceUnit.Miles else DistanceUnit.Kilometres,
            )
        }
    }
}
