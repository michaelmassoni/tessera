package io.github.michaelmassoni.tessera.health.engine.strength

import io.github.michaelmassoni.tessera.health.engine.Units
import io.github.michaelmassoni.tessera.health.engine.WeightUnit
import kotlin.math.roundToLong

/** Lifting weights: stored in kg, shown and typed in the user's unit (Settings > Workouts). */
object Weights {
    fun show(
        kg: Double,
        unit: WeightUnit,
    ): Double = if (unit == WeightUnit.Pounds) kg / Units.KG_PER_LB else kg

    /** To kg, to the gram, so switching units back shows the number typed. */
    fun store(
        value: Double,
        unit: WeightUnit,
    ): Double = (if (unit == WeightUnit.Pounds) value * Units.KG_PER_LB else value).let { (it * 1000).roundToLong() / 1000.0 }

    /** "60", "62.5", "135": up to two decimals, none when whole. */
    fun number(value: Double): String {
        val hundredths = (value * 100).roundToLong()
        return when {
            hundredths % 100 == 0L -> (hundredths / 100).toString()
            hundredths % 10 == 0L -> "%d.%d".format(hundredths / 100, (hundredths % 100) / 10)
            else -> "%d.%02d".format(hundredths / 100, hundredths % 100)
        }
    }

    fun text(
        kg: Double,
        unit: WeightUnit,
    ): String = number(show(kg, unit))
}
