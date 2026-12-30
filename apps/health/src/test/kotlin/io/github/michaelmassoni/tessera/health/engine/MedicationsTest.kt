package io.github.michaelmassoni.tessera.health.engine

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class MedicationsTest {
    // A Wednesday.
    private val today = LocalDate.of(2026, 12, 16)
    private val zone = ZoneId.of("Australia/Melbourne")
    private val morning = DoseTime("am", 8 * 60)
    private val evening = DoseTime("pm", 20 * 60, 2.0)

    private fun medication(
        id: String = "mag",
        name: String = id,
        start: LocalDate = today.minusDays(10),
        end: LocalDate? = null,
        repeat: Repeat = Repeat.Daily,
        times: List<DoseTime> = listOf(morning),
        created: LocalDate = start,
        createdMinutes: Int = 0,
    ) = Medication(
        id = id,
        name = name,
        plans = listOf(PlanFrom(start.toEpochDay(), repeat, times)),
        courses = listOf(Course(start.toEpochDay(), end?.toEpochDay())),
        created = created.toEpochDay(),
        createdMinutes = createdMinutes,
    )

    private fun key(
        date: LocalDate,
        time: DoseTime = morning,
        id: String = "mag",
    ) = DoseKey(id, date.toEpochDay(), time.id)

    private fun MedicationData.take(
        vararg keys: DoseKey,
        status: DoseStatus? = DoseStatus.Taken,
        now: LocalDateTime = today.atTime(9, 0),
    ) = answer(keys.toList(), status, now, zone)

    private fun MedicationData.state(date: LocalDate) = state(medications.first(), date, today)

    private fun ms(at: LocalDateTime) = at.atZone(zone).toInstant().toEpochMilli()

    @Test fun `a day is taken, partly taken, skipped, missed or off`() {
        val med = medication(end = today.minusDays(1), times = listOf(morning, evening))
        val days = (1L..5).map { today.minusDays(it) }
        val data =
            MedicationData(listOf(med))
                .take(key(days[0]), key(days[0], evening), key(days[1]), key(days[3]))
                .take(key(days[2]), key(days[2], evening), key(days[3], evening), status = DoseStatus.Skipped)
        assertEquals(
            listOf(DayState.Taken, DayState.Partly, DayState.Skipped, DayState.Partly, DayState.Missed),
            days.map { data.state(it) },
        )
        assertEquals(DayState.Off, data.state(today))
        assertEquals(DayState.Off, data.state(today.minusDays(11)))
        assertEquals(4 to 20, data.adherence(med, today))
    }

    @Test fun `today waits until it's answered`() {
        val data = MedicationData(listOf(medication(times = listOf(morning, evening)))).take(key(today))
        assertEquals(DayState.Due, data.state(today))
        assertEquals(DayState.Due, data.state(today.plusDays(1)))
        assertEquals(DayState.Taken, data.take(key(today, evening)).state(today))
    }

    @Test fun `days before it was added have no record until filled in`() {
        val med = medication(created = today, createdMinutes = 12 * 60, times = listOf(morning, evening))
        val data = MedicationData(listOf(med))
        assertEquals(DayState.NoRecord, data.state(today.minusDays(3)))
        assertEquals(0 to 0, data.adherence(med, today))
        // Ten earlier days of two, and this morning's: the evening's is still to come.
        val earlier = data.unrecorded(med)
        assertEquals(21, earlier.size)
        val filled = data.answer(earlier.map { it.key }, DoseStatus.Taken, today.atTime(12, 0), zone)
        assertEquals(DayState.Taken, filled.state(today.minusDays(10)))
        assertEquals(DayState.Due, filled.state(today))
        // Filled in at the time it was due.
        assertEquals(ms(today.minusDays(10).atTime(8, 0)), filled.dose(key(today.minusDays(10)))?.log?.at)
        // A morning dose from before it was added doesn't count against the next day.
        assertEquals(DayState.Taken, data.take(key(today, evening)).state(med, today, today.plusDays(1)))
    }

    @Test fun `answering twice records one dose, and clearing takes it back`() {
        val data = MedicationData(listOf(medication()))
        val once = data.take(key(today))
        assertEquals(once, once.take(key(today), now = today.atTime(10, 0)))
        assertEquals(1, once.logs.size)
        val skipped = once.take(key(today), status = DoseStatus.Skipped)
        assertEquals(listOf(DoseStatus.Skipped), skipped.logs.map { it.status })
        assertEquals(data, skipped.take(key(today), status = null))
        // A dose that isn't there can't be answered.
        assertEquals(data, data.take(key(today, evening)))
    }

    @Test fun `weekdays and every few days`() {
        val weekdays = medication(repeat = Repeat.Weekdays(setOf(1, 3)))
        assertTrue(weekdays.scheduled(today))
        assertFalse(weekdays.scheduled(today.minusDays(1)))
        val third = medication(repeat = Repeat.EveryDays(3, today.minusDays(9).toEpochDay()))
        assertEquals(listOf(0L, 3L, 6L, 9L), (0L..10).filter { third.scheduled(today.minusDays(it)) })
        assertFalse(medication(repeat = Repeat.AsNeeded).scheduled(today))
    }

    @Test fun `a changed plan leaves earlier days alone`() {
        val med = medication(times = listOf(morning, evening))
        val changed = med.withPlan(Repeat.Daily, listOf(morning.copy(minutes = 9 * 60)), today)
        val data = MedicationData(listOf(changed))
        assertEquals(2, data.doses(changed, today.minusDays(1)).size)
        assertEquals(listOf(540), data.doses(changed, today).map { it.time.minutes })
        // Again the same day replaces it; the same plan changes nothing.
        assertEquals(2, changed.withPlan(Repeat.Daily, listOf(evening), today).plans.size)
        assertEquals(changed, changed.withPlan(changed.plan.repeat, changed.plan.times, today.plusDays(1)))
    }

    @Test fun `an answer keeps its time and amount when the dose changes or goes`() {
        val med = medication(times = listOf(morning, evening))
        val data = MedicationData(listOf(med)).take(key(today), key(today, evening))
        val moved = data.save(med.withPlan(Repeat.Daily, listOf(morning.copy(minutes = 600, amount = 3.0)), today))
        val doses = moved.doses(moved.medications.single(), today)
        assertEquals(listOf(480 to 1.0, 1200 to 2.0), doses.map { it.time.minutes to it.time.amount })
        assertTrue(doses.all { it.taken })
    }

    @Test fun `stopping and restarting makes courses with a gap that isn't missed`() {
        val med = medication()
        val stopped = MedicationData(listOf(med)).stop(med, today)
        assertEquals(DayState.Off, stopped.state(today))
        assertEquals(DayState.Missed, stopped.state(today.minusDays(1)))
        assertFalse(stopped.medications.single().current(today))
        val later = today.plusDays(5)
        val again = stopped.save(stopped.medications.single().restart(later))
        assertEquals(
            2,
            again.medications
                .single()
                .courses.size,
        )
        assertEquals(DayState.Off, again.state(again.medications.single(), today.plusDays(2), later))
        assertEquals(DayState.Due, again.state(again.medications.single(), later, later))
        // Restarting one that's going does nothing.
        assertEquals(med, med.restart(today))
    }

    @Test fun `stopping after today's dose keeps today, and before the first day drops the course`() {
        val med = medication(times = listOf(morning, evening))
        val taken = MedicationData(listOf(med)).take(key(today)).let { it.stop(med, today) }
        // The evening dose is no longer due, listed or reminded of.
        assertEquals(DayState.Taken, taken.state(today))
        assertEquals(listOf(480), taken.checklist(today.atTime(9, 0)).map { it.time.minutes })
        assertNull(next(taken, today.atTime(9, 0)))
        assertFalse(taken.medications.single().current(today))
        // Started again the same day, it is.
        val again = taken.save(taken.medications.single().restart(today))
        assertEquals(DayState.Due, again.state(today))
        assertEquals(ms(today.atTime(20, 0)), next(again, today.atTime(9, 0)))
        val future = medication(start = today.plusDays(3))
        assertEquals(
            emptyList<Course>(),
            MedicationData(listOf(future))
                .stop(future, today)
                .medications
                .single()
                .courses,
        )
    }

    @Test fun `every few days counts from a restart`() {
        val med = medication(repeat = Repeat.EveryDays(2, today.minusDays(10).toEpochDay()), end = today.minusDays(2))
        val again = med.restart(today.plusDays(1))
        assertTrue(again.scheduled(today.plusDays(1)))
        assertFalse(again.scheduled(today.plusDays(2)))
        assertTrue(again.scheduled(today.minusDays(2)))
    }

    @Test fun `last night's dose stays on the list for six hours`() {
        val med = medication(times = listOf(morning, DoseTime("late", 22 * 60)))
        val data = MedicationData(listOf(med))

        fun list(now: LocalDateTime) = data.checklist(now).map { it.due }
        val yesterday = today.minusDays(1)
        assertEquals(yesterday.atTime(22, 0), list(today.atTime(0, 30)).first())
        assertEquals(today.atTime(8, 0), list(today.atTime(4, 30)).first())
        // Taken after midnight, it's still yesterday's.
        val late = data.take(DoseKey("mag", yesterday.toEpochDay(), "late"), now = today.atTime(0, 30))
        assertEquals(ms(today.atTime(0, 30)), late.logs.single().at)
        assertEquals(yesterday.toEpochDay(), late.logs.single().day)
    }

    @Test fun `deleting takes its doses with it`() {
        val data = MedicationData(listOf(medication(), medication("iron"))).take(key(today), key(today, id = "iron"))
        assertEquals(listOf("iron"), data.delete("mag").logs.map { it.medicationId })
    }

    @Test fun `a dose key survives being written down`() {
        val key = DoseKey("a|b", 20_000, "am")
        assertEquals(key, DoseKey.parse(key.toString()))
        assertNull(DoseKey.parse("nonsense"))
    }

    @Test fun `everything survives the file`() {
        val data =
            MedicationData(
                listOf(
                    medication(repeat = Repeat.EveryDays(3, 1)).copy(stock = Stock(30.0, 5), reminder = ReminderLevel.Critical),
                    medication("b", repeat = Repeat.Weekdays(setOf(1))),
                    medication("c", repeat = Repeat.AsNeeded),
                    medication("d"),
                ),
            ).take(key(today, id = "d"))
        assertEquals(1, data.logs.size)
        assertEquals(data, Json.decodeFromString<MedicationData>(Json.encodeToString(MedicationData.serializer(), data)))
    }

    @Test fun `the widget lists doses less the skipped ones`() {
        val data =
            MedicationData(listOf(medication(times = listOf(morning, evening)), medication("iron")))
                .take(key(today))
                .take(key(today, id = "iron"), status = DoseStatus.Skipped)
        assertEquals(listOf("mag" to true, "mag" to false), Widget.doses(data, today.atTime(9, 0)).map { it.name to it.taken })
    }

    @Test fun `the export has medications and doses`() {
        val med = medication(name = "Magnesium, citrate", end = today, times = listOf(morning, evening))
        val data = MedicationData(listOf(med)).take(key(today))
        val (header, row) = Export.medications(data, today).trim().lines()
        assertEquals("id,name,kind,strength,form,note,schedule,times,courses,reminder,stock,stock_unit", header)
        assertEquals(
            "mag,\"Magnesium, citrate\",medication,,capsule,,daily,08:00x1.0 capsule; 20:00x2.0 capsule,2026-12-06..2026-12-16,normal,,",
            row,
        )
        assertEquals(
            "mag,\"Magnesium, citrate\",2026-12-16,08:00,taken,2026-12-16T09:00+11:00,1.0,capsule",
            Export
                .doses(data)
                .trim()
                .lines()
                .last(),
        )
    }

    // Reminders

    private fun next(
        data: MedicationData,
        now: LocalDateTime,
    ) = MedicationReminderPlan(data, zone).next(ms(now))

    private fun due(
        data: MedicationData,
        checked: LocalDateTime,
        now: LocalDateTime,
    ) = MedicationReminderPlan(data, zone).due(ms(checked), ms(now))

    @Test fun `the next reminder is the next unanswered dose`() {
        val data = MedicationData(listOf(medication(times = listOf(morning, evening))))
        assertEquals(ms(today.atTime(8, 0)), next(data, today.atTime(7, 0)))
        assertEquals(ms(today.atTime(20, 0)), next(data, today.atTime(8, 0)))
        assertEquals(ms(today.plusDays(1).atTime(8, 0)), next(data.take(key(today, evening)), today.atTime(9, 0)))
        assertNull(next(MedicationData(listOf(medication().copy(reminder = ReminderLevel.Off))), today.atTime(7, 0)))
        assertNull(next(MedicationData(listOf(medication(end = today.minusDays(1)))), today.atTime(7, 0)))
        val future = medication(start = today.plusDays(200))
        assertEquals(ms(today.plusDays(200).atTime(8, 0)), next(MedicationData(listOf(future)), today.atTime(7, 0)))
    }

    @Test fun `doses at one time share a reminder`() {
        val off = medication("off").copy(reminder = ReminderLevel.Off)
        val data = MedicationData(listOf(medication(), medication("iron"), off, medication("late", times = listOf(evening))))
        val group = due(data, today.atTime(7, 0), today.atTime(8, 1)).single()
        assertEquals(listOf("mag", "iron"), group.doses.map { it.medication.id })
        assertEquals(480, group.minutes)
    }

    @Test fun `a reminder missed while the phone was off is shown, answered and old ones aren't`() {
        val data = MedicationData(listOf(medication(times = listOf(morning, evening))))
        val checked = today.minusDays(3).atTime(8, 0)
        assertEquals(listOf(480), due(data, checked, today.atTime(11, 0)).map { it.minutes })
        assertEquals(emptyList<DoseGroup>(), due(data.take(key(today)), checked, today.atTime(11, 0)))
        // Already looked at: not again.
        assertEquals(emptyList<DoseGroup>(), due(data, today.atTime(8, 0), today.atTime(11, 0)))
    }

    @Test fun `reminders keep to the clock when it changes and across time zones`() {
        val data = MedicationData(listOf(medication(start = LocalDate.of(2026, 10, 1))))
        // Melbourne's clocks go forward on 4 October 2026: 8:00 is 23 hours after the day before's.
        val before = LocalDate.of(2026, 10, 3).atTime(8, 0)
        assertEquals(23 * 3_600_000L, next(data, before)!! - ms(before))
        val perth = ZoneId.of("Australia/Perth")
        val at = MedicationReminderPlan(data, perth).next(ms(today.atTime(9, 0)))
        assertEquals(today.atTime(8, 0), MedicationReminderPlan.localTime(at!!, perth))
    }

    // Critical

    private fun critical(vararg times: DoseTime = arrayOf(morning)) =
        MedicationData(listOf(medication(times = times.toList()).copy(reminder = ReminderLevel.Critical)))

    /** Every alert from [from] until [to], as the alarms would come. */
    private fun alerts(
        data: MedicationData,
        from: LocalDateTime,
        to: LocalDateTime,
        snoozed: Map<DoseKey, Long> = emptyMap(),
    ): List<LocalDateTime> {
        val plan = MedicationReminderPlan(data, zone, snoozed)
        return generateSequence(plan.next(ms(from))) {
            plan.next(it)
        }.takeWhile { it <= ms(to) }.map { MedicationReminderPlan.localTime(it, zone) }.toList()
    }

    @Test fun `a critical dose repeats for two hours, until it is answered`() {
        val data = critical()
        val all = alerts(data, today.atTime(7, 0), today.atTime(23, 0))
        assertEquals((0L..12).map { today.atTime(8, 0).plusMinutes(it * 10) }, all)
        assertEquals(5, alerts(data.copy(repeatMinutes = 30), today.atTime(7, 0), today.atTime(23, 0)).size)
        assertEquals(emptyList<LocalDateTime>(), alerts(data.take(key(today)), today.atTime(8, 5), today.atTime(23, 0)))
        assertEquals(
            emptyList<LocalDateTime>(),
            alerts(data.take(key(today), status = DoseStatus.Skipped), today.atTime(8, 5), today.atTime(23, 0)),
        )
    }

    @Test fun `a snooze is silent until it ends, then repeats start over`() {
        val until = today.atTime(8, 13)
        val snoozed = mapOf(key(today) to ms(until))
        val all = alerts(critical(), today.atTime(8, 3), today.atTime(23, 0), snoozed)
        assertEquals(listOf(until, until.plusMinutes(10)), all.take(2))
        assertEquals(today.atTime(9, 53), all.last())
        // Snoozed at the very end of the two hours, it still comes back once.
        val late = mapOf(key(today) to ms(today.atTime(10, 5)))
        assertEquals(listOf(today.atTime(10, 5)), alerts(critical(), today.atTime(9, 55), today.atTime(23, 0), late))
        val plan = MedicationReminderPlan(critical(), zone, snoozed)
        assertEquals(emptyList<DoseGroup>(), plan.due(ms(today.atTime(8, 3)), ms(today.atTime(8, 12))))
        assertEquals(1, plan.due(ms(today.atTime(8, 12)), ms(until)).size)
    }

    @Test fun `repeats carry on past midnight, and do not hide the next day's first dose`() {
        val data = critical(DoseTime("first", 5), DoseTime("late", 23 * 60 + 30))
        val all = alerts(data, today.atTime(23, 45), today.plusDays(1).atTime(0, 20))
        assertEquals(listOf("23:50", "00:00", "00:05", "00:10", "00:15", "00:20"), all.map { it.toLocalTime().toString() })
    }

    @Test fun `critical and normal doses at one time are separate, and missed repeats are one reminder`() {
        val data = critical().save(medication("iron"))
        val groups = due(data, today.atTime(7, 0), today.atTime(9, 45))
        assertEquals(
            setOf("mag" to true, "iron" to false),
            groups
                .map {
                    it.doses
                        .single()
                        .medication.id to it.critical
                }.toSet(),
        )
        assertEquals(2, groups.map { it.id }.toSet().size)
        assertEquals(listOf(true), due(data, today.atTime(9, 45), today.atTime(9, 50)).map { it.critical })
        assertEquals(ms(today.atTime(8, 0)), MedicationReminderPlan(data, zone).next(ms(today.atTime(7, 0)), criticalOnly = true))
        assertNull(MedicationReminderPlan(data.delete("mag"), zone).next(ms(today.atTime(7, 0)), criticalOnly = true))
    }

    @Test fun `a critical dose from before it was added does not nag`() {
        val med = medication(created = today, createdMinutes = 9 * 60).copy(reminder = ReminderLevel.Critical)
        assertEquals(ms(today.plusDays(1).atTime(8, 0)), next(MedicationData(listOf(med)), today.atTime(9, 0)))
    }

    // Any time

    private fun anyTime(count: Int = 1) = medication(times = List(count) { DoseTime("any$it", 20 * 60, 5.0, anyTime = true) })

    @Test fun `an any-time dose is due all day, after the timed ones, and missed only once the day is over`() {
        val data = MedicationData(listOf(anyTime())).save(medication("late", times = listOf(DoseTime("late", 23 * 60))))
        assertEquals(listOf("late", "any0"), data.checklist(today.atTime(23, 50)).filter { it.date == today }.map { it.time.id })
        val next = today.plusDays(1)
        assertEquals(
            setOf("late", "any0"),
            data
                .checklist(next.atTime(4, 0))
                .filter { it.date == today }
                .map { it.time.id }
                .toSet(),
        )
        assertEquals(emptyList<Dose>(), data.checklist(next.atTime(6, 1)).filter { it.date == today })
    }

    @Test fun `one added in the evening can still be taken that day`() {
        val med = anyTime().copy(created = today.toEpochDay(), createdMinutes = 22 * 60)
        assertEquals(false, MedicationData(listOf(med)).doses(med, today).single().unrecorded)
    }

    @Test fun `an any-time dose reminds once, at the time chosen, of what is left`() {
        val data = MedicationData(listOf(anyTime(2)))
        assertEquals(ms(today.atTime(20, 0)), next(data, today.atTime(9, 0)))
        val one = data.answer(listOf(DoseKey("mag", today.toEpochDay(), "any0")), DoseStatus.Taken, today.atTime(9, 0), zone)
        val group = due(one, today.atTime(9, 0), today.atTime(20, 0)).single()
        assertEquals(true, group.anyTime)
        assertEquals(listOf("any1"), group.doses.map { it.time.id })
    }

    @Test fun `an answer stays an any-time one when the plan gets set times`() {
        val med = anyTime()
        val data =
            MedicationData(
                listOf(med),
            ).answer(listOf(DoseKey("mag", today.toEpochDay(), "any0")), DoseStatus.Taken, today.atTime(9, 0), zone)
        val changed = med.withPlan(Repeat.Daily, listOf(morning), today)
        assertEquals(listOf(false, true), data.save(changed).doses(changed, today).map { it.time.anyTime })
    }
}
