package io.github.michaelmassoni.tessera.health.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.zip.ZipInputStream

class SummaryTest {
    private val utc10 = 10 * 3600

    private fun at(
        date: String,
        time: String,
        offset: Int = utc10,
    ) = LocalDateTime.parse("${date}T$time").toInstant(ZoneOffset.ofTotalSeconds(offset)).toEpochMilli()

    private fun reading(
        start: Long,
        value: Double,
        end: Long = start,
        second: Double? = null,
        offset: Int = utc10,
    ) = Reading("id$start", start, end, offset, value, second)

    @Test
    fun readingsAverageByLocalDayWithRange() {
        val days =
            Summaries.daily(
                listOf(
                    reading(at("2026-12-01", "07:00"), 70.0),
                    reading(at("2026-12-01", "21:00"), 71.0),
                    // 23:30 local on the 1st is the 1st, though it's the 1st in UTC too.
                    reading(at("2026-12-01", "23:30"), 72.0),
                    reading(at("2026-12-02", "00:30"), 69.0),
                ),
                Kind.Reading,
            )
        assertEquals(71.0, days.getValue(LocalDate.parse("2026-12-01")).value, 1e-9)
        assertEquals(70.0, days.getValue(LocalDate.parse("2026-12-01")).min, 1e-9)
        assertEquals(72.0, days.getValue(LocalDate.parse("2026-12-01")).max, 1e-9)
        assertEquals(69.0, days.getValue(LocalDate.parse("2026-12-02")).value, 1e-9)
    }

    @Test
    fun aRecordKeepsItsOwnZoneOffset() {
        // 23:00 in UTC-5 is the next day in UTC+10, but the reading belongs to the day it was taken.
        val r = reading(at("2026-12-01", "23:00", -5 * 3600), 70.0, offset = -5 * 3600)
        assertEquals(LocalDate.parse("2026-12-01"), Summaries.dayOf(r, Kind.Reading))
    }

    @Test
    fun sleepCrossingMidnightBelongsToTheMorning() {
        val start = at("2026-11-30", "23:00")
        val end = at("2026-12-01", "06:30")
        val days = Summaries.daily(listOf(reading(start, Summaries.hours(start, end), end)), Kind.Duration)
        assertEquals(setOf(LocalDate.parse("2026-12-01")), days.keys)
        assertEquals(7.5, days.values.single().value, 1e-9)
    }

    @Test
    fun bloodPressureAveragesBothValues() {
        val day =
            Summaries.daily(
                listOf(reading(at("2026-12-01", "08:00"), 120.0, second = 80.0), reading(at("2026-12-01", "20:00"), 130.0, second = 90.0)),
                Kind.Reading,
            )
        assertEquals(125.0, day.values.single().value, 1e-9)
        assertEquals(85.0, day.values.single().second!!, 1e-9)
    }

    @Test
    fun weekIsTheCalendarWeek() {
        val today = LocalDate.parse("2026-12-01") // a Tuesday
        val period = Period.of(Span.Week, today, 0, DayOfWeek.MONDAY)
        assertEquals(LocalDate.parse("2026-11-30"), period.start)
        assertEquals(LocalDate.parse("2026-12-06"), period.end)
        val buckets =
            Summaries.buckets(
                mapOf(
                    today to Day(5000.0),
                    LocalDate.parse("2026-11-30") to Day(3000.0),
                    LocalDate.parse("2026-11-29") to Day(1.0),
                ),
                period,
            )
        assertEquals(7, buckets.size)
        assertEquals(3000.0, buckets.first().value!!, 1e-9)
        assertEquals(5000.0, buckets[1].value!!, 1e-9)
        assertNull(buckets.last().value)
        // A Sunday-first locale, a week back.
        val sunday = Period.of(Span.Week, today, 1, DayOfWeek.SUNDAY)
        assertEquals(LocalDate.parse("2026-11-22"), sunday.start)
        assertEquals(LocalDate.parse("2026-11-28"), sunday.end)
    }

    @Test
    fun periodsGoBack() {
        val today = LocalDate.parse("2026-03-31")
        val month = Period.of(Span.Month, today, 1, DayOfWeek.MONDAY)
        assertEquals(LocalDate.parse("2026-02-01"), month.start)
        assertEquals(LocalDate.parse("2026-02-28"), month.end)
        assertEquals(LocalDate.parse("2026-03-30"), Period.of(Span.Day, today, 1, DayOfWeek.MONDAY).start)
        val year = Period.of(Span.Year, today, 2, DayOfWeek.MONDAY)
        assertEquals(LocalDate.parse("2024-01-01"), year.start)
        assertEquals(LocalDate.parse("2024-12-31"), year.end)
    }

    @Test
    fun threeMonthsIsThirteenWeeksAveraged() {
        val today = LocalDate.parse("2026-12-01")
        val period = Period.of(Span.Quarter, today, 0, DayOfWeek.MONDAY)
        assertEquals(LocalDate.parse("2026-12-06"), period.end)
        assertEquals(LocalDate.parse("2026-09-07"), period.start)
        val buckets = Summaries.buckets(mapOf(today to Day(4000.0), LocalDate.parse("2026-11-30") to Day(6000.0)), period)
        assertEquals(13, buckets.size)
        assertEquals(5000.0, buckets.last().value!!, 1e-9)
        assertNull(buckets.first().value)
        val before = Period.of(Span.Quarter, today, 1, DayOfWeek.MONDAY)
        assertEquals(period.start.minusDays(1), before.end)
    }

    @Test
    fun yearBucketsAverageEachMonth() {
        val today = LocalDate.parse("2026-12-15")
        val days =
            mapOf(
                LocalDate.parse("2026-12-01") to Day(4000.0),
                LocalDate.parse("2026-12-02") to Day(6000.0),
                LocalDate.parse("2026-01-10") to Day(1000.0),
                // Last year: not in this one.
                LocalDate.parse("2025-12-10") to Day(9000.0),
            )
        val buckets = Summaries.buckets(days, Period.of(Span.Year, today, 0, DayOfWeek.MONDAY))
        assertEquals(12, buckets.size)
        assertEquals(LocalDate.parse("2026-01-01"), buckets.first().start)
        assertEquals(1000.0, buckets.first().value!!, 1e-9)
        assertEquals(5000.0, buckets.last().value!!, 1e-9)
        assertEquals(4000.0, buckets.last().min!!, 1e-9)
    }

    @Test
    fun statsCoverThePeriodsDays() {
        val today = LocalDate.parse("2026-12-01")
        val days = mapOf(today to Day(2.0), today.minusDays(1) to Day(4.0, 3.0, 6.0), today.minusDays(30) to Day(100.0))
        val stats = Summaries.stats(days, Period.of(Span.Week, today, 0, DayOfWeek.MONDAY))!!
        assertEquals(3.0, stats.first, 1e-9)
        assertEquals(2.0, stats.second, 1e-9)
        assertEquals(6.0, stats.third, 1e-9)
        assertNull(Summaries.stats(days, Period.of(Span.Week, today, 2, DayOfWeek.MONDAY)))
    }

    @Test
    fun dayReadingsGoByHour() {
        val hours =
            Summaries.hours(
                listOf(
                    reading(at("2026-12-01", "08:10"), 120.0, second = 80.0),
                    reading(at("2026-12-01", "08:50"), 130.0, second = 90.0),
                    reading(at("2026-12-02", "08:10"), 99.0),
                ),
                LocalDate.parse("2026-12-01"),
            )
        assertEquals(24, hours.size)
        assertEquals(125.0, hours[8].value!!, 1e-9)
        assertEquals(130.0, hours[8].max!!, 1e-9)
        assertEquals(85.0, hours[8].second!!, 1e-9)
        assertNull(hours[9].value)
    }

    @Test
    fun axisStepsAreRound() {
        val steps = Axes.of(listOf(6240.0, 9273.0, 8000.0), fromZero = true)
        assertEquals(listOf(0.0, 5000.0, 10000.0), steps.ticks)
        assertEquals(10000.0, steps.max, 1e-9)
        val weight = Axes.of(listOf(73.6, 74.4), fromZero = false)
        assertTrue(weight.min <= 73.6 && weight.max >= 74.4)
        assertTrue(weight.ticks.size in 3..5)
        assertEquals(listOf(0.0, 1.0), Axes.of(emptyList(), true).ticks)
        // One reading: a few kilograms either side, not from zero.
        val one = Axes.of(listOf(74.0), fromZero = false)
        assertTrue(one.min >= 70.0 && one.max <= 78.0 && one.min < 74.0 && one.max > 74.0)
    }

    @Test
    fun usualIsTheMedianOfThePreviousThirtyDays() {
        val today = LocalDate.parse("2026-12-01")
        val days = (1L..5).associate { today.minusDays(it) to Day(it * 1000.0) } + (today to Day(99_999.0))
        assertEquals(3000.0, Summaries.usual(days, today)!!, 1e-9)
        assertNull(Summaries.usual(mapOf(today.minusDays(1) to Day(1.0)), today))
        assertEquals(Compared.Usual, Summaries.compare(3100.0, 3000.0))
        assertEquals(Compared.Above, Summaries.compare(4000.0, 3000.0))
        assertEquals(Compared.Below, Summaries.compare(2000.0, 3000.0))
    }
}

class UnitsTest {
    @Test
    fun conversionsRoundTrip() {
        val imperial = Units(WeightUnit.Pounds, TemperatureUnit.Fahrenheit, GlucoseUnit.MgPerDecilitre, DistanceUnit.Miles)
        for (metric in listOf(Metric.Weight, Metric.BodyTemperature, Metric.BloodGlucose, Metric.Distance)) {
            assertEquals(42.0, imperial.store(metric, imperial.show(metric, 42.0)), 1e-9)
        }
        assertEquals(98.6, imperial.show(Metric.BodyTemperature, 37.0), 1e-9)
        assertEquals(154.32, imperial.show(Metric.Weight, 70.0), 0.01)
        assertEquals(90.08, imperial.show(Metric.BloodGlucose, 5.0), 0.01)
        assertEquals(1.5, Units().show(Metric.Distance, 1500.0), 1e-9)
    }

    @Test
    fun countryDefaults() {
        assertEquals(WeightUnit.Kilograms, Units.forCountry("AU").weight)
        assertEquals(TemperatureUnit.Fahrenheit, Units.forCountry("US").temperature)
        assertEquals(DistanceUnit.Miles, Units.forCountry("GB").distance)
        assertEquals(TemperatureUnit.Celsius, Units.forCountry("GB").temperature)
    }

    @Test
    fun plausibleValues() {
        assertTrue(Units().plausible(Metric.Weight, 72.0))
        assertFalse(Units().plausible(Metric.Weight, 0.0))
        assertFalse(Units().plausible(Metric.OxygenSaturation, 120.0))
        assertTrue(Units(weight = WeightUnit.Pounds).plausible(Metric.Weight, 160.0))
    }
}

class HabitsTest {
    private val monday = LocalDate.parse("2026-11-30")

    private fun habit(
        schedule: Schedule,
        created: LocalDate = monday.minusWeeks(4),
        target: Int = 1,
    ) = Habit.create("h", "Read", schedule, created, target)

    private fun done(vararg dates: LocalDate) = dates.map { CheckIn("h", it.toEpochDay()) }

    @Test
    fun dailyStreakCountsBackAndTodayNotDoneDoesntBreakIt() {
        val h = habit(Schedule.Daily)
        val p = HabitProgress(h, done(monday.minusDays(1), monday.minusDays(2), monday.minusDays(4)))
        assertEquals(2, p.streak(monday))
        val withToday = HabitProgress(h, done(monday, monday.minusDays(1), monday.minusDays(2)))
        assertEquals(3, withToday.streak(monday))
    }

    @Test
    fun skippedDaysDontBreakAWeekdayStreak() {
        // Monday, Wednesday, Friday.
        val h = habit(Schedule.Weekdays(setOf(1, 3, 5)))
        val friday = monday.minusDays(3)
        val wednesday = monday.minusDays(5)
        val p = HabitProgress(h, done(monday, friday, wednesday))
        assertEquals(3, p.streak(monday))
        // Not done on Monday yet: Friday and Wednesday still count.
        assertEquals(2, HabitProgress(h, done(friday, wednesday)).streak(monday))
        assertFalse(p.scheduled(monday.plusDays(1)))
    }

    @Test
    fun weeklyTargetCountsWeeks() {
        val h = habit(Schedule.PerWeek(2))
        val lastWeek = monday.minusWeeks(1)
        val twoWeeksAgo = monday.minusWeeks(2)
        val p = HabitProgress(h, done(lastWeek, lastWeek.plusDays(3), twoWeeksAgo.plusDays(1), twoWeeksAgo.plusDays(6)))
        // This week isn't met yet, but it isn't over: last two weeks count.
        assertEquals(2, p.streak(monday))
        assertTrue(p.due(monday))
        val met = HabitProgress(h, done(monday, monday.plusDays(1), lastWeek, lastWeek.plusDays(1)))
        assertFalse(met.due(monday.plusDays(2)))
    }

    @Test
    fun weeklyHabitShowsItsWeek() {
        val h = habit(Schedule.PerWeek(3), created = monday.minusWeeks(6))
        val lastWeek = monday.minusWeeks(1)
        // Twice on Tuesday counts as one day.
        val checkIns = done(monday, monday.plusDays(1), monday.plusDays(1)) + done(lastWeek, lastWeek.plusDays(2), lastWeek.plusDays(4))
        val p = HabitProgress(h, checkIns)
        val wednesday = monday.plusDays(2)
        assertEquals(2 to 3, p.week(wednesday))
        assertTrue(p.onToday(wednesday))
        // Last week met, this one not yet: the window is the four weeks to last week.
        assertEquals(1 to 4, p.weeksMet(wednesday))
        val met = HabitProgress(h, checkIns + done(wednesday))
        assertEquals(2 to 4, met.weeksMet(wednesday))
        // Met and not done that day: off Today until next week.
        assertFalse(met.onToday(wednesday.plusDays(1)))
        assertTrue(met.onToday(monday.plusWeeks(1)))
        // A habit with days has no week.
        assertEquals(null, HabitProgress(habit(Schedule.Daily), checkIns).week(wednesday))
        // Added this week: no full week to count yet.
        assertEquals(0 to 0, HabitProgress(habit(Schedule.PerWeek(3), created = monday), emptyList()).weeksMet(wednesday))
    }

    @Test
    fun targetCountsCheckIns() {
        val h = habit(Schedule.Daily, target = 3)
        val two = HabitProgress(h, listOf(CheckIn("h", monday.toEpochDay(), 2)))
        assertFalse(two.done(monday))
        assertTrue(HabitProgress(h, listOf(CheckIn("h", monday.toEpochDay(), 3))).done(monday))
    }

    @Test
    fun automaticGoalCompletesFromTheMetric() {
        val h = habit(Schedule.Daily).copy(auto = AutoGoal(Metric.Steps, 10_000.0))
        val p = HabitProgress(h, emptyList(), mapOf(monday to Day(12_000.0), monday.minusDays(1) to Day(4_000.0)))
        assertTrue(p.done(monday))
        assertFalse(p.done(monday.minusDays(1)))
    }

    @Test
    fun aScheduleChangeKeepsPastDays() {
        val h = habit(Schedule.Daily).withSchedule(Schedule.Weekdays(setOf(1)), monday)
        // Sunday was daily, so it counts; from Monday only Mondays do.
        val p = HabitProgress(h, done(monday, monday.minusDays(1), monday.minusDays(2)))
        assertTrue(p.scheduled(monday.minusDays(1)))
        assertFalse(p.scheduled(monday.plusDays(1)))
        assertEquals(3, p.streak(monday))
        // Changed again the same day: replaced, not stacked.
        assertEquals(2, h.withSchedule(Schedule.PerWeek(3), monday).schedules.size)
    }

    @Test
    fun bestStreakAndCompletion() {
        val h = habit(Schedule.Daily, created = monday.minusDays(9))
        val p = HabitProgress(h, done(*(9L downTo 5).map { monday.minusDays(it) }.toTypedArray(), monday.minusDays(2), monday.minusDays(1)))
        assertEquals(5, p.best(monday))
        assertEquals(2, p.streak(monday))
        // 9 days so far (today not done isn't counted), 7 done.
        assertEquals(7.0 / 9, p.completion(monday)!!, 1e-9)
    }

    @Test
    fun gridIsThirteenWeeksEndingThisWeek() {
        val h = habit(Schedule.Weekdays(setOf(1)), created = monday.minusWeeks(1))
        val grid = HabitProgress(h, done(monday.minusWeeks(1))).grid(monday)
        assertEquals(13, grid.size)
        assertEquals(monday, grid.last().first().first)
        assertEquals(Cell.Done, grid[11][0].second)
        assertEquals(Cell.Off, grid[11][1].second)
        assertEquals(Cell.Before, grid[0][0].second)
        assertEquals(Cell.Future, grid[12][1].second)
    }

    @Test
    fun checkInAddsAndTakesBack() {
        var data = HealthData(habits = listOf(habit(Schedule.Daily)))
        data = data.checkIn("h", monday, 1).checkIn("h", monday, 1)
        assertEquals(2, data.checkIns.single().count)
        data = data.checkIn("h", monday, -5)
        assertTrue(data.checkIns.isEmpty())
        assertTrue(
            data
                .checkIn("h", monday, 1)
                .deleteHabit("h")
                .checkIns
                .isEmpty(),
        )
    }
}

class StepCounterTest {
    private val boot = 1_000_000L

    @Test
    fun firstReadOnlySetsTheStart() {
        val (state, interval) = StepCounter.next(null, 500, boot + 60_000, boot)
        assertNull(interval)
        assertEquals(500, state.counter)
    }

    @Test
    fun stepsSinceTheLastRead() {
        val previous = StepState(500, boot + 60_000, boot)
        val (_, interval) = StepCounter.next(previous, 800, boot + 960_000, boot + 20)
        assertEquals(StepInterval(boot + 60_000, boot + 960_000, 300), interval)
    }

    @Test
    fun aRestartCountsFromZeroSinceTheRestart() {
        val previous = StepState(5000, boot + 60_000, boot)
        val newBoot = boot + 600_000
        val (_, interval) = StepCounter.next(previous, 120, newBoot + 300_000, newBoot)
        assertEquals(StepInterval(newBoot, newBoot + 300_000, 120), interval)
    }

    @Test
    fun nothingWalkedWritesNothing() {
        val previous = StepState(500, boot + 60_000, boot)
        assertNull(StepCounter.next(previous, 500, boot + 960_000, boot).second)
        // A clock set back: no interval, and the state moves on.
        assertNull(StepCounter.next(previous, 600, boot, boot).second)
    }
}

class ExportTest {
    @Test
    fun zipHoldsTheThreeFilesWithQuotedCells() {
        val day = LocalDate.parse("2026-12-01")
        val data =
            HealthData(
                habits = listOf(Habit.create("h", "Stretch, then walk", Schedule.Weekdays(setOf(1, 3)), day).copy(reminder = 8 * 60 + 5)),
                checkIns = listOf(CheckIn("h", day.toEpochDay(), 2, "felt \"good\"")),
                customTypes = listOf(CustomType("m", "Mood", scale = true)),
                customEntries =
                    listOf(
                        CustomEntry(
                            "e",
                            "m",
                            LocalDateTime.parse("2026-12-01T10:00").toInstant(ZoneOffset.ofHours(10)).toEpochMilli(),
                            36_000,
                            4.0,
                        ),
                    ),
            )
        val files = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(Export.zip(data, MedicationData()))).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                files[entry.name] = zip.readBytes().decodeToString()
            }
        }
        assertEquals(setOf("habits.csv", "checkins.csv", "measurements.csv", "medications.csv", "doses.csv"), files.keys)
        assertTrue(files.getValue("habits.csv").contains("h,\"Stretch, then walk\",weekdays:1 3,1,08:05,false,2026-12-01"))
        assertTrue(files.getValue("checkins.csv").contains("2026-12-01,2,\"felt \"\"good\"\"\""))
        assertTrue(files.getValue("measurements.csv").contains("Mood,1-5,2026-12-01T10:00+10:00,4.0"))
    }
}
