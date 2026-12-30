package io.github.michaelmassoni.tessera.health.engine

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

/** Which days a medication is due on, within its course (docs/health.md, Medications). */
@Serializable
sealed interface Repeat {
    @Serializable
    @SerialName("daily")
    data object Daily : Repeat

    /** On these days of the week (1 = Monday … 7 = Sunday). */
    @Serializable
    @SerialName("weekdays")
    data class Weekdays(
        val days: Set<Int>,
    ) : Repeat

    /** Every [every] days, counted from [from] (an epoch day). */
    @Serializable
    @SerialName("every_days")
    data class EveryDays(
        val every: Int,
        val from: Long,
    ) : Repeat

    /** No days of its own: logged when taken, never missed. */
    @Serializable
    @SerialName("as_needed")
    data object AsNeeded : Repeat
}

/** One of a day's doses. [id] stays when its time or amount changes, so an answer keeps its dose. */
@Serializable
data class DoseTime(
    val id: String,
    /** Minutes after midnight; for an [anyTime] dose, when to remind of it if it isn't taken by then. */
    val minutes: Int,
    val amount: Double = 1.0,
    /** To take on the day, at no set time. */
    val anyTime: Boolean = false,
    val unit: DoseUnit = DoseUnit.Capsule,
) {
    val time: LocalTime get() = LocalTime.of(minutes / 60, minutes % 60)
}

/** The days and doses in force from [from] (an epoch day) on. */
@Serializable
data class PlanFrom(
    val from: Long,
    val repeat: Repeat,
    val times: List<DoseTime>,
)

/** A stretch of days on a medication, both ends included; without [end] it's still going. */
@Serializable
data class Course(
    val start: Long,
    val end: Long? = null,
    /** Stopped during [end], after a dose that day: its other doses are no longer due. */
    val stopped: Boolean = false,
) {
    operator fun contains(day: Long): Boolean = day >= start && (end == null || day <= end)

    /** Whether it still has doses to come on [day], or later. */
    fun goingOn(day: Long): Boolean = end == null || end > day || (end == day && !stopped)
}

/** Which it is: the words for it differ, and only a medication can be Critical. */
@Serializable
enum class MedicationKind { Medication, Supplement }

@Serializable
enum class ReminderLevel { Off, Normal, Critical }

@Serializable
data class Medication(
    val id: String,
    val name: String,
    val kind: MedicationKind = MedicationKind.Medication,
    /** Of each capsule, tablet and so on: "500 mg". */
    val strength: String = "",
    val form: DoseForm = DoseForm.Capsule,
    /** "With food". */
    val note: String = "",
    /** The plans in force, oldest first; the last is the current one. Never empty. */
    val plans: List<PlanFrom>,
    /** Oldest first. The last is the current one, or the last there was. */
    val courses: List<Course>,
    val reminder: ReminderLevel = ReminderLevel.Normal,
    val stock: Stock? = null,
    /** When it was added (epoch day, minutes after midnight): earlier doses not filled in have no record, rather than being missed. */
    val created: Long,
    val createdMinutes: Int = 0,
) {
    val plan: PlanFrom get() = plans.last()

    /** Taken when it's needed: no days, no reminders, and never missed. */
    val asNeeded: Boolean get() = plan.repeat == Repeat.AsNeeded

    fun planOn(day: Long): PlanFrom = plans.lastOrNull { it.from <= day } ?: plans.first()

    /** Being taken on [today], or starting later. */
    fun current(today: LocalDate): Boolean = courses.any { it.goingOn(today.toEpochDay()) }

    /** Whether [date] is one of its days. */
    fun scheduled(date: LocalDate): Boolean {
        val day = date.toEpochDay()
        if (courses.none { day in it }) return false
        return when (val repeat = planOn(day).repeat) {
            Repeat.Daily -> true
            is Repeat.Weekdays -> date.dayOfWeek.value in repeat.days
            is Repeat.EveryDays -> Math.floorMod(day - repeat.from, repeat.every.coerceAtLeast(1).toLong()) == 0L
            Repeat.AsNeeded -> false
        }
    }

    /** Changes the days and doses from [today] on; earlier days keep the ones they had. */
    fun withPlan(
        repeat: Repeat,
        times: List<DoseTime>,
        today: LocalDate,
    ): Medication {
        val sorted = times.sortedWith(compareBy({ it.anyTime }, { it.minutes }))
        if (repeat == plan.repeat && sorted == plan.times) return this
        val day = today.toEpochDay()
        // Changed again the same day: replace, don't stack.
        return copy(plans = plans.filter { it.from < day } + PlanFrom(day, repeat, sorted))
    }

    /** Moves the current course's ends. */
    fun withCourse(
        start: LocalDate,
        end: LocalDate?,
    ): Medication = copy(courses = courses.dropLast(1) + Course(start.toEpochDay(), end?.toEpochDay()))

    /** A new course from [today], unless one is going. "Every N days" counts from it. */
    fun restart(today: LocalDate): Medication {
        if (current(today)) return this
        val day = today.toEpochDay()
        val restarted = copy(courses = courses + Course(day))
        val repeat = plan.repeat as? Repeat.EveryDays ?: return restarted
        return restarted.withPlan(repeat.copy(from = day), plan.times, today)
    }
}

@Serializable
enum class DoseStatus { Taken, Skipped }

/** An answer to one dose. There's at most one for a medication, day and dose. */
@Serializable
data class DoseLog(
    val medicationId: String,
    /** The day the dose belongs to (epoch day), even when taken after midnight. */
    val day: Long,
    /** The [DoseTime]'s id; an id of its own for an as-needed dose. */
    val timeId: String,
    val status: DoseStatus,
    /** When it was taken or skipped (epoch ms), and the zone's offset then in seconds. */
    val at: Long,
    val offset: Int,
    val amount: Double,
    val unit: DoseUnit = DoseUnit.Capsule,
    /** The time it was due, in minutes after midnight; for an as-needed dose, when it was taken. */
    val minutes: Int,
    val anyTime: Boolean = false,
) {
    val asNeeded: Boolean get() = timeId.startsWith(AS_NEEDED)

    companion object {
        /** Begins the [timeId] of an as-needed dose. */
        const val AS_NEEDED = "needed-"
    }
}

/** A dose on a day, with its answer if it has one. */
data class Dose(
    val medication: Medication,
    val date: LocalDate,
    val time: DoseTime,
    val log: DoseLog?,
) {
    val key: DoseKey get() = DoseKey(medication.id, date.toEpochDay(), time.id)
    val due: LocalDateTime get() = date.atTime(time.time)

    /** From when it counts as late: its time, or the end of the day for one to take at any time. */
    private val lateFrom: LocalDateTime get() = if (time.anyTime) date.plusDays(1).atStartOfDay() else due

    /** Late, but still answerable as if on time (docs/health.md, Today). */
    fun inTime(now: LocalDateTime): Boolean = lateFrom.isAfter(now.minusHours(MedicationData.LATE_HOURS))

    val taken: Boolean get() = log?.status == DoseStatus.Taken
    val skipped: Boolean get() = log?.status == DoseStatus.Skipped
    val asNeeded: Boolean get() = log?.asNeeded == true

    /** Due before the medication was added, and not filled in since. */
    val unrecorded: Boolean
        get() {
            val day = date.toEpochDay()
            val before =
                day < medication.created || (day == medication.created && !time.anyTime && time.minutes < medication.createdMinutes)
            return log == null && before
        }
}

/** Which dose a tick, a notification or a widget row is about. */
data class DoseKey(
    val medicationId: String,
    val day: Long,
    val timeId: String,
) {
    override fun toString(): String = "$day|$timeId|$medicationId"

    companion object {
        fun parse(text: String): DoseKey? {
            val parts = text.split('|', limit = 3)
            if (parts.size < 3) return null
            return DoseKey(parts[2], parts[0].toLongOrNull() ?: return null, parts[1])
        }
    }
}

/** A day on a medication's calendar. */
enum class DayState {
    /** Not one of its days. */
    Off,

    /** Before the medication was added, and not filled in. */
    NoRecord,

    /** Today or later, with a dose still to answer. */
    Due,
    Taken,

    /** Some doses taken, not all. */
    Partly,

    /** Every dose skipped on purpose. */
    Skipped,
    Missed,
}

/** Everything in `medications.json`. */
@Serializable
data class MedicationData(
    val medications: List<Medication> = emptyList(),
    val logs: List<DoseLog> = emptyList(),
    /** Minutes between a Critical reminder and the next (docs/health.md, Medications, Reminders). */
    val repeatMinutes: Int = 10,
    /** Under how many days' stock to say it's running low (docs/health.md, Stock). */
    val lowDays: Int = 7,
) {
    fun medication(id: String): Medication? = medications.firstOrNull { it.id == id }

    fun save(medication: Medication): MedicationData {
        val exists = medications.any { it.id == medication.id }
        return copy(
            medications = if (exists) medications.map { if (it.id == medication.id) medication else it } else medications + medication,
        )
    }

    fun delete(id: String): MedicationData =
        copy(medications = medications.filterNot { it.id == id }, logs = logs.filterNot { it.medicationId == id })

    /** [medication]'s doses on [date], by time: those planned, and any answered that the plan no longer has. */
    fun doses(
        medication: Medication,
        date: LocalDate,
    ): List<Dose> {
        val day = date.toEpochDay()
        val answered = logs.filter { it.day == day && it.medicationId == medication.id }.associateBy { it.timeId }
        // On the day it was stopped, only what was answered counts.
        val whole = medication.courses.any { day in it && !(it.stopped && it.end == day) }
        val planned = if (whole && medication.scheduled(date)) medication.planOn(day).times else emptyList()
        // An answered dose keeps the time and amount it was answered with.
        val doses =
            planned.map { time ->
                val log = answered[time.id]
                Dose(medication, date, if (log == null) time else DoseTime(time.id, log.minutes, log.amount, log.anyTime, log.unit), log)
            }
        val others =
            (answered - planned.map { it.id }.toSet()).values.map {
                Dose(medication, date, DoseTime(it.timeId, it.minutes, it.amount, it.anyTime, it.unit), it)
            }
        return (doses + others).sortedWith(compareBy({ it.time.anyTime }, { it.time.minutes }))
    }

    fun dose(key: DoseKey): Dose? {
        val medication = medication(key.medicationId) ?: return null
        return doses(medication, LocalDate.ofEpochDay(key.day)).firstOrNull { it.time.id == key.timeId }
    }

    /**
     * The doses to tick off at [now], by time and then those for any time: today's, after yesterday's unanswered ones that were
     * due in the last [LATE_HOURS] hours, so a 22:00 dose can still be answered after midnight. As-needed ones aren't on it.
     */
    fun checklist(now: LocalDateTime): List<Dose> {
        val today = now.toLocalDate()
        val late =
            medications
                .flatMap { doses(it, today.minusDays(1)) }
                .filter { it.log == null && !it.unrecorded && it.inTime(now) }
        val due = medications.flatMap { doses(it, today) }.filterNot { it.asNeeded }
        return (late + due).sortedWith(compareBy({ it.date }, { it.time.anyTime }, { it.time.minutes }))
    }

    /**
     * Sets (or with a null [status] clears) the answer to each of [keys]. Setting the same answer
     * again changes nothing, so a double tap can't record a dose twice. A dose on the checklist is
     * answered at [now]; an earlier one, being filled in, at the time it was due.
     */
    fun answer(
        keys: List<DoseKey>,
        status: DoseStatus?,
        now: LocalDateTime,
        zone: ZoneId,
    ): MedicationData =
        keys.fold(this) { data, key ->
            val dose = data.dose(key) ?: return@fold data
            if (dose.log?.status == status) return@fold data
            val rest = data.logs.filterNot { it.medicationId == key.medicationId && it.day == key.day && it.timeId == key.timeId }
            if (status == null) return@fold data.copy(logs = rest)
            val recent = dose.date == now.toLocalDate() || dose.inTime(now)
            val at = (if (recent) now else dose.due).atZone(zone)
            val log =
                DoseLog(
                    medicationId = key.medicationId,
                    day = key.day,
                    timeId = key.timeId,
                    status = status,
                    at = at.toInstant().toEpochMilli(),
                    offset = at.offset.totalSeconds,
                    amount = dose.time.amount,
                    unit = dose.time.unit,
                    minutes = dose.time.minutes,
                    anyTime = dose.time.anyTime,
                )
            data.copy(logs = rest + log)
        }

    /** The doses before [medication] was added that nothing was recorded for. */
    fun unrecorded(medication: Medication): List<Dose> {
        val first = medication.courses.minOfOrNull { it.start } ?: return emptyList()
        return (first..medication.created).flatMap { doses(medication, LocalDate.ofEpochDay(it)) }.filter { it.unrecorded }
    }

    /**
     * Ends the course on [today] if a dose was answered today, otherwise yesterday, so today's
     * doses aren't left waiting. A course that never began goes.
     */
    fun stop(
        medication: Medication,
        today: LocalDate,
    ): MedicationData {
        val day = today.toEpochDay()
        val answered = logs.any { it.medicationId == medication.id && it.day == day }
        val end = if (answered) day else day - 1
        val courses =
            medication.courses
                .map { if (it.goingOn(day)) it.copy(end = end, stopped = answered) else it }
                .filter { checkNotNull(it.end) >= it.start }
        return save(medication.copy(courses = courses))
    }

    fun state(
        medication: Medication,
        date: LocalDate,
        today: LocalDate,
    ): DayState {
        val all = doses(medication, date)
        // On the day it changed to as needed, the doses that were due decide.
        val doses = all.filterNot { it.asNeeded }.ifEmpty { all }
        if (doses.isEmpty()) return DayState.Off
        val counted = doses.filterNot { it.unrecorded }
        if (counted.isEmpty()) return if (date == today) DayState.Due else DayState.NoRecord
        val taken = counted.count { it.taken }
        return when {
            taken == counted.size -> DayState.Taken
            !date.isBefore(today) && counted.any { it.log == null } -> DayState.Due
            taken > 0 -> DayState.Partly
            counted.all { it.skipped } -> DayState.Skipped
            else -> DayState.Missed
        }
    }

    /** Doses taken, and doses there were, in the [days] to [today], less those taken as needed. Doses still to answer today and ones with no record don't count. */
    fun adherence(
        medication: Medication,
        today: LocalDate,
        days: Int = 30,
    ): Pair<Int, Int> {
        val counted =
            (0L until days)
                .flatMap { doses(medication, today.minusDays(it)) }
                .filterNot { it.asNeeded || it.unrecorded || (it.log == null && it.date == today) }
        return counted.count { it.taken } to counted.size
    }

    /** The as-needed doses taken in the [days] to [today]. */
    fun takenAsNeeded(
        medication: Medication,
        today: LocalDate,
        days: Int = 30,
    ): Int {
        val last = today.toEpochDay()
        return logs.count { it.medicationId == medication.id && it.asNeeded && it.day in (last - days + 1)..last }
    }

    companion object {
        const val LATE_HOURS = 6L

        fun newId(): String = UUID.randomUUID().toString()
    }
}
