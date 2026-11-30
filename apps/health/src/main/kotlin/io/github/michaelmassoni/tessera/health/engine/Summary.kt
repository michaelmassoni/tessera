package io.github.michaelmassoni.tessera.health.engine

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import kotlin.math.abs

/** A day's value: the total, or the average of the day's readings with their range. */
data class Day(
    val value: Double,
    val min: Double = value,
    val max: Double = value,
    /** Diastolic blood pressure, averaged. */
    val second: Double? = null,
)

/** A metric's days, and the records behind them (empty for totals, which come as daily sums). */
data class Series(
    val days: Map<LocalDate, Day>,
    val records: List<Reading> = emptyList(),
) {
    /** The latest day with a value, on or before [today]. */
    fun latest(today: LocalDate): Pair<LocalDate, Day>? = days.filterKeys { it <= today }.maxByOrNull { it.key }?.toPair()

    companion object {
        val Empty = Series(emptyMap())
    }
}

/** A chart's span. */
enum class Span { Week, Month, Year }

/** One bar or point of a chart: a day, or (for a year) a month's average. */
data class Bucket(
    val start: LocalDate,
    val value: Double?,
    val min: Double? = value,
    val max: Double? = value,
    val second: Double? = null,
)

/** How a value compares with the user's usual. */
enum class Compared { Above, Usual, Below }

object Summaries {
    /** The local day a record belongs to: sleep to the morning it ends, everything else to when it started. */
    fun dayOf(
        reading: Reading,
        kind: Kind,
    ): LocalDate {
        val at = if (kind == Kind.Sleep) reading.end else reading.start
        return Instant.ofEpochMilli(at).atOffset(ZoneOffset.ofTotalSeconds(reading.offset)).toLocalDate()
    }

    /** Groups records into days: summed for totals and sleep (in hours), averaged for readings. */
    fun daily(
        readings: List<Reading>,
        kind: Kind,
    ): Map<LocalDate, Day> =
        readings.groupBy { dayOf(it, kind) }.mapValues { (_, day) ->
            when (kind) {
                Kind.Total -> {
                    Day(day.sumOf { it.value })
                }

                Kind.Sleep -> {
                    Day(day.sumOf { it.value })
                }

                Kind.Reading -> {
                    val seconds = day.mapNotNull { it.second }
                    Day(
                        value = day.map { it.value }.average(),
                        min = day.minOf { it.value },
                        max = day.maxOf { it.value },
                        second = seconds.takeIf { it.isNotEmpty() }?.average(),
                    )
                }
            }
        }

    /** A sleep session's length in hours. */
    fun hours(
        start: Long,
        end: Long,
    ): Double = (end - start).coerceAtLeast(0) / 3_600_000.0

    /**
     * The chart for [span] ending [today]: a bucket per day for a week or a month, per month for a
     * year (the average of the month's days, so a year of steps reads as steps a day).
     */
    fun buckets(
        days: Map<LocalDate, Day>,
        span: Span,
        today: LocalDate,
    ): List<Bucket> =
        when (span) {
            Span.Week, Span.Month -> {
                val count = if (span == Span.Week) 7L else 30L
                (count - 1 downTo 0).map { back ->
                    val date = today.minusDays(back)
                    val day = days[date]
                    Bucket(date, day?.value, day?.min, day?.max, day?.second)
                }
            }

            Span.Year -> {
                val last = YearMonth.from(today)
                (11L downTo 0).map { back ->
                    val month = last.minusMonths(back)
                    val inMonth = days.filterKeys { YearMonth.from(it) == month && it <= today }.values
                    if (inMonth.isEmpty()) {
                        Bucket(month.atDay(1), null)
                    } else {
                        val seconds = inMonth.mapNotNull { it.second }
                        Bucket(
                            start = month.atDay(1),
                            value = inMonth.map { it.value }.average(),
                            min = inMonth.minOf { it.min },
                            max = inMonth.maxOf { it.max },
                            second = seconds.takeIf { it.isNotEmpty() }?.average(),
                        )
                    }
                }
            }
        }

    /** The period's average, lowest and highest over buckets that have a value; null when none has. */
    fun stats(buckets: List<Bucket>): Triple<Double, Double, Double>? {
        val with = buckets.filter { it.value != null }
        if (with.isEmpty()) return null
        return Triple(with.map { it.value!! }.average(), with.minOf { it.min ?: it.value!! }, with.maxOf { it.max ?: it.value!! })
    }

    /** The user's usual: the median of the 30 days before [today] that have a value; null with fewer than 3. */
    fun usual(
        days: Map<LocalDate, Day>,
        today: LocalDate,
    ): Double? {
        val values =
            days
                .filterKeys { it < today && it >= today.minusDays(30) }
                .values
                .map { it.value }
                .sorted()
        if (values.size < 3) return null
        val mid = values.size / 2
        return if (values.size % 2 == 1) values[mid] else (values[mid - 1] + values[mid]) / 2
    }

    /** Within 5% of the usual counts as usual. */
    fun compare(
        value: Double,
        usual: Double,
    ): Compared =
        when {
            usual == 0.0 -> if (value == 0.0) Compared.Usual else Compared.Above
            abs(value - usual) / usual <= 0.05 -> Compared.Usual
            value > usual -> Compared.Above
            else -> Compared.Below
        }
}
