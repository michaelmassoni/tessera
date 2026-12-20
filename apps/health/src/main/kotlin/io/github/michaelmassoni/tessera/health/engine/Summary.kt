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

/** A chart's span: D, W, M, 3M, Y. */
enum class Span { Day, Week, Month, Quarter, Year }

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
        val at = if (kind == Kind.Duration) reading.end else reading.start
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

                Kind.Duration -> {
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
     * The chart for [period]: a bucket per day for a week or a month, per week for 3 months (the
     * average of its days), per month for a year (likewise, so a year of steps reads as steps a day).
     * A day has none here: its hours come from [hourly] and [hours].
     */
    fun buckets(
        days: Map<LocalDate, Day>,
        period: Period,
    ): List<Bucket> =
        when (period.span) {
            Span.Day -> {
                emptyList()
            }

            Span.Week, Span.Month -> {
                period.dates().map { date ->
                    val day = days[date]
                    Bucket(date, day?.value, day?.min, day?.max, day?.second)
                }
            }

            Span.Quarter -> {
                generateSequence(period.start) { it.plusWeeks(1) }
                    .takeWhile { it <= period.end }
                    .map { week -> average(week, days.filterKeys { it >= week && it < week.plusWeeks(1) }.values) }
                    .toList()
            }

            Span.Year -> {
                (1..12).map { m ->
                    val month = YearMonth.of(period.start.year, m)
                    average(month.atDay(1), days.filterKeys { YearMonth.from(it) == month }.values)
                }
            }
        }

    private fun average(
        start: LocalDate,
        days: Collection<Day>,
    ): Bucket {
        if (days.isEmpty()) return Bucket(start, null)
        val seconds = days.mapNotNull { it.second }
        return Bucket(
            start = start,
            value = days.map { it.value }.average(),
            min = days.minOf { it.min },
            max = days.maxOf { it.max },
            second = seconds.takeIf { it.isNotEmpty() }?.average(),
        )
    }

    /** A day of totals as 24 hourly bars, from Health Connect's hourly sums (missing hours empty). */
    fun hourly(
        date: LocalDate,
        sums: Map<Int, Double>,
    ): List<Bucket> = (0 until 24).map { Bucket(date, sums[it]) }

    /** A day of readings as 24 hours, each the average of the readings taken in it. */
    fun hours(
        records: List<Reading>,
        date: LocalDate,
    ): List<Bucket> {
        val byHour =
            records
                .filter { dayOf(it, Kind.Reading) == date }
                .groupBy { Instant.ofEpochMilli(it.start).atOffset(ZoneOffset.ofTotalSeconds(it.offset)).hour }
        return (0 until 24).map { h ->
            val list = byHour[h].orEmpty()
            if (list.isEmpty()) {
                Bucket(date, null)
            } else {
                val seconds = list.mapNotNull { it.second }
                Bucket(
                    date,
                    list.map { it.value }.average(),
                    list.minOf { it.value },
                    list.maxOf { it.value },
                    seconds.takeIf { it.isNotEmpty() }?.average(),
                )
            }
        }
    }

    /** The average, lowest and highest of the period's days that have a value; null when none has. */
    fun stats(
        days: Map<LocalDate, Day>,
        period: Period,
    ): Triple<Double, Double, Double>? {
        val with = days.filterKeys { it >= period.start && it <= period.end }.values
        if (with.isEmpty()) return null
        return Triple(with.map { it.value }.average(), with.minOf { it.min }, with.maxOf { it.max })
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
