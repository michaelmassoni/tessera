package io.github.michaelmassoni.tessera.health.engine

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/** The dates a chart covers, [start] to [end] inclusive. [back] is how many periods before the current one. */
data class Period(
    val span: Span,
    val start: LocalDate,
    val end: LocalDate,
    val back: Int,
) {
    fun dates(): List<LocalDate> = generateSequence(start) { it.plusDays(1) }.takeWhile { it <= end }.toList()

    val current: Boolean get() = back == 0

    companion object {
        /**
         * The [span] [back] periods before the one holding [today]. Weeks start on [firstDay] (the
         * locale's); 3 months is the 13 weeks ending with this one; months and years are calendar ones.
         */
        fun of(
            span: Span,
            today: LocalDate,
            back: Int,
            firstDay: DayOfWeek,
        ): Period {
            val week = today.with(TemporalAdjusters.previousOrSame(firstDay))
            return when (span) {
                Span.Day -> {
                    val d = today.minusDays(back.toLong())
                    Period(span, d, d, back)
                }

                Span.Week -> {
                    val s = week.minusWeeks(back.toLong())
                    Period(span, s, s.plusDays(6), back)
                }

                Span.Month -> {
                    val m = YearMonth.from(today).minusMonths(back.toLong())
                    Period(span, m.atDay(1), m.atEndOfMonth(), back)
                }

                Span.Quarter -> {
                    val last = week.minusWeeks(13L * back)
                    Period(span, last.minusWeeks(12), last.plusDays(6), back)
                }

                Span.Year -> {
                    val y = today.year - back
                    Period(span, LocalDate.of(y, 1, 1), LocalDate.of(y, 12, 31), back)
                }
            }
        }
    }
}

/** A chart's value axis: its range and the labelled values in it. */
data class Axis(
    val min: Double,
    val max: Double,
    val ticks: List<Double>,
)

object Axes {
    /**
     * An axis over [values] with about three steps of a round size (1, 2, 2.5 or 5 times a power of
     * ten). From zero for bars; around the values for a line.
     */
    fun of(
        values: List<Double>,
        fromZero: Boolean,
        /** Round step sizes, as a multiple of a power of ten; durations leave out 2.5. */
        rounds: List<Double> = listOf(1.0, 2.0, 2.5, 5.0),
    ): Axis {
        if (values.isEmpty()) return Axis(0.0, 1.0, listOf(0.0, 1.0))
        val hi = values.max()
        val lo = if (fromZero) 0.0 else values.min()
        // One value (or all equal): a little either side of it, not down to zero.
        val range =
            (hi - lo).takeIf { it > 0 }
                ?: if (fromZero) kotlin.math.abs(hi).takeIf { it > 0 } ?: 1.0 else maxOf(kotlin.math.abs(hi) * 0.05, 1.0)
        val step = round(range / 3, rounds)
        var min = if (fromZero) 0.0 else floor(lo / step) * step
        var max = ceil(hi / step) * step
        // A value on a step: a step either side, so it sits inside the chart.
        if (!fromZero && min == lo) min -= step
        if (max <= min || (!fromZero && max == hi && lo == hi)) max += step
        val ticks = generateSequence(min) { it + step }.takeWhile { it <= max + step / 2 }.toList()
        return Axis(min, max, ticks)
    }

    private fun round(
        raw: Double,
        rounds: List<Double>,
    ): Double {
        val power = 10.0.pow(floor(log10(raw)))
        val f = raw / power
        return (rounds.firstOrNull { f <= it } ?: 10.0) * power
    }
}
