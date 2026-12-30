package io.github.michaelmassoni.tessera.health.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class StockTest {
    // A Wednesday.
    private val today = LocalDate.of(2026, 12, 16)
    private val zone = ZoneId.of("Australia/Melbourne")
    private val morning = DoseTime("am", 8 * 60)
    private val evening = DoseTime("pm", 20 * 60, 2.0)

    private fun ms(at: LocalDateTime) = at.atZone(zone).toInstant().toEpochMilli()

    private fun medication(
        repeat: Repeat = Repeat.Daily,
        times: List<DoseTime> = listOf(morning, evening),
        stock: Stock? = Stock(10.0, ms(today.atTime(7, 0))),
        end: LocalDate? = null,
    ) = Medication(
        id = "m",
        name = "Magnesium",
        plans = listOf(PlanFrom(today.minusDays(10).toEpochDay(), repeat, times)),
        courses = listOf(Course(today.minusDays(10).toEpochDay(), end?.toEpochDay())),
        stock = stock,
        created = today.minusDays(10).toEpochDay(),
    )

    private fun data(medication: Medication) = MedicationData(listOf(medication))

    private fun MedicationData.answer(
        time: DoseTime,
        status: DoseStatus?,
        date: LocalDate = today,
        at: LocalDateTime = today.atTime(9, 0),
    ) = answer(listOf(DoseKey("m", date.toEpochDay(), time.id)), status, at, zone)

    private fun MedicationData.supply() = supply(medications.single(), today)

    @Test fun `doses taken come off the stock, and come back when taken back`() {
        val start = data(medication())
        assertEquals(10.0, start.supply()?.left)
        val taken = start.answer(morning, DoseStatus.Taken)
        assertEquals(9.0, taken.supply()?.left)
        assertEquals(9.0, taken.answer(evening, DoseStatus.Skipped).supply()?.left)
        assertEquals(10.0, taken.answer(morning, null).supply()?.left)
        assertNull(data(medication(stock = null)).supply())
    }

    @Test fun `a dose from before the stock was set doesn't come off it`() {
        val filledIn = data(medication()).answer(evening, DoseStatus.Taken, date = today.minusDays(3))
        assertEquals(10.0, filledIn.supply()?.left)
    }

    @Test fun `how many days it covers counts today's doses still to take`() {
        // Three a day: today, tomorrow and the day after take nine.
        assertEquals(3, data(medication()).supply()?.days)
        assertEquals(3, data(medication()).answer(morning, DoseStatus.Taken).supply()?.days)
        assertEquals(0, data(medication(stock = Stock(1.0, 0))).supply()?.days)
        // Mondays only: the 21st and 28th are covered, the 4th isn't.
        val mondays = medication(Repeat.Weekdays(setOf(1)), listOf(morning), Stock(2.0, 0))
        assertEquals(19, data(mondays).supply()?.days)
        // It outlasts the course, or a year.
        assertNull(data(medication(end = today.plusDays(1))).supply()?.days)
        assertNull(data(medication(stock = Stock(5_000.0, 0))).supply()?.days)
    }

    @Test fun `weights convert, other units don't`() {
        val dose = DoseTime("c", 1200, 500.0, anyTime = true, unit = DoseUnit.Milligram)
        val tub = medication(times = listOf(dose), stock = Stock(5.0, 0, DoseUnit.Gram)).copy(form = DoseForm.Powder)
        assertEquals(4.5, data(tub).answer(dose, DoseStatus.Taken).supply()?.left)
        assertEquals(10, data(tub).supply()?.days)
        assertEquals(listOf(DoseUnit.Milligram, DoseUnit.Gram, DoseUnit.Microgram), DoseUnit.Milligram.stockUnits(DoseForm.Powder))
        assertEquals(listOf(DoseUnit.Capsule), DoseUnit.Capsule.stockUnits(DoseForm.Capsule))
        val changed = data(tub.copy(stock = Stock(60.0, 0, DoseUnit.Capsule))).supply()
        assertEquals(true, changed?.mismatched)
        assertNull(changed?.days)
        assertFalse(changed!!.low(7))
    }

    @Test fun `small amounts add up`() {
        val dose = morning.copy(amount = 0.1)
        val data = data(medication(times = listOf(dose), stock = Stock(0.3, 0)))
        assertEquals(3, data.supply()?.days)
        val taken = (0L..2).fold(data) { all, back -> all.answer(dose, DoseStatus.Taken, date = today.minusDays(back)) }
        assertEquals(0.0, taken.supply()?.left)
    }

    @Test fun `a refill adds to what's left`() {
        val now = ms(today.atTime(10, 0))
        val taken = data(medication()).answer(morning, DoseStatus.Taken)
        val refilled = taken.refill("m", 30.0, now, today)
        assertEquals(39.0, refilled.supply()?.left)
        assertEquals(40.0, refilled.answer(morning, null).supply()?.left)
        // More was taken than there was: the refill isn't used up by that.
        val over = data(medication(stock = Stock(0.5, 0))).answer(morning, DoseStatus.Taken)
        assertEquals(0.0, over.supply()?.left)
        assertEquals(30.0, over.refill("m", 30.0, now, today).supply()?.left)
    }

    @Test fun `running low is a week's worth, for what's being taken`() {
        assertEquals(1, data(medication()).runningLow(today).size)
        assertEquals(0, data(medication()).copy(lowDays = 2).runningLow(today).size)
        assertEquals(0, data(medication(stock = Stock(60.0, 0))).runningLow(today).size)
        assertEquals(0, data(medication(end = today.minusDays(1))).runningLow(today).size)
    }

    @Test fun `as needed is never due or missed, and is taken when it is`() {
        val needed = medication(Repeat.AsNeeded, listOf(morning.copy(amount = 2.0)), Stock(16.0, 0))
        val data = data(needed)
        assertTrue(data.checklist(today.atTime(9, 0)).isEmpty())
        assertEquals(DayState.Off, data.state(needed, today.minusDays(1), today))
        assertEquals(8, data.supply()?.doses)
        assertNull(MedicationReminderPlan(data, zone).next(ms(today.atTime(7, 0))))

        val at = today.atTime(14, 20)
        // A double tap is one dose.
        val once = data.take("m", at, zone).take("m", at.plusSeconds(1), zone)
        assertEquals(1, once.logs.size)
        val twice = once.take("m", today.atTime(19, 0), zone)
        assertEquals(12.0, twice.supply()?.left)
        assertEquals(19 * 60, twice.lastTaken(needed)?.minutes)
        assertEquals(DayState.Taken, twice.state(needed, today, today))
        assertEquals(2, twice.takenAsNeeded(needed, today))
        assertEquals(0 to 0, twice.adherence(needed, today))
        assertTrue(twice.checklist(today.atTime(20, 0)).isEmpty())
        assertEquals(1, twice.runningLow(today).size)

        val last = twice.doses(needed, today).last()
        assertEquals(1, twice.answer(listOf(last.key), null, at, zone).logs.size)
    }

    @Test fun `a day changed to as needed is still judged by the doses that were due`() {
        val before = data(medication(stock = null)).answer(evening, DoseStatus.Skipped)
        val changed = before.medications.single().withPlan(Repeat.AsNeeded, listOf(morning), today)
        val data = before.save(changed).take("m", today.atTime(14, 0), zone)
        assertEquals(DayState.Skipped, data.state(changed, today, today))
        assertEquals(DayState.Missed, data.state(changed, today.minusDays(1), today))
        assertEquals(listOf("pm"), data.checklist(today.atTime(15, 0)).map { it.time.id })
    }
}
