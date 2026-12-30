package io.github.michaelmassoni.tessera.health.engine

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** The doses due at one time, which share a notification; Critical ones have their own. */
data class DoseGroup(
    val date: LocalDate,
    val minutes: Int,
    val doses: List<Dose>,
    val critical: Boolean = false,
    /** Doses with no set time, not taken by the time to remind of them. */
    val anyTime: Boolean = false,
) {
    /** The same for the same day, time and level, so a notification is replaced rather than added. */
    val id: String get() = "${date.toEpochDay()}@$minutes" + (if (critical) "!" else "") + if (anyTime) "~" else ""
    val time: LocalTime get() = LocalTime.of(minutes / 60, minutes % 60)
}

val Medication.critical: Boolean get() = reminder == ReminderLevel.Critical

/**
 * When medications remind (docs/health.md, Medications, Reminders). Times are epoch ms. A Normal dose
 * alerts once, at its time. A Critical one alerts again every [MedicationData.repeatMinutes] for
 * [REPEAT_FOR_MS], until it's answered; snoozed, it starts over from the end of the snooze.
 */
class MedicationReminderPlan(
    private val data: MedicationData,
    private val zone: ZoneId,
    /** When doses are snoozed until. */
    private val snoozed: Map<DoseKey, Long> = emptyMap(),
) {
    private fun alerts(dose: Dose): List<Long> {
        val at =
            dose.due
                .atZone(zone)
                .toInstant()
                .toEpochMilli()
        if (!dose.medication.critical) return listOf(at)
        val from = snoozed[dose.key] ?: at
        val step = data.repeatMinutes.coerceAtLeast(MIN_REPEAT) * 60_000L
        return (from..maxOf(from, at + REPEAT_FOR_MS) step step).toList()
    }

    private fun reminds(dose: Dose) = dose.log == null && !dose.unrecorded && dose.medication.reminder != ReminderLevel.Off

    /** The next alert after [now], or null; of Critical doses alone with [criticalOnly]. */
    fun next(
        now: Long,
        criticalOnly: Boolean = false,
    ): Long? {
        val today = localTime(now, zone).toLocalDate()
        return data.medications
            .filter { it.critical || !criticalOnly }
            .mapNotNull { next(it, today, now) }
            .minOrNull()
    }

    private fun next(
        medication: Medication,
        today: LocalDate,
        now: Long,
    ): Long? {
        val start = medication.courses.filter { it.goingOn(today.toEpochDay()) }.minOfOrNull { it.start } ?: return null
        val from = maxOf(today, LocalDate.ofEpochDay(start))

        fun on(date: LocalDate) =
            data
                .doses(medication, date)
                .filter(::reminds)
                .flatMap(::alerts)
                .filter { it > now }
                .minOrNull()
        // From yesterday, whose last dose may still repeat; two days at a time, as those repeats can
        // come after the next day's first dose.
        return (-1..DAYS_AHEAD).firstNotNullOfOrNull { ahead ->
            listOfNotNull(on(from.plusDays(ahead)), on(from.plusDays(ahead + 1))).minOrNull()
        }
    }

    /**
     * What to remind of at [now]: unanswered doses with an alert after [checked], when reminders
     * were last looked at (so one missed while the phone was off is still shown), while they're on
     * the checklist. Several missed alerts of a dose are one reminder.
     */
    fun due(
        checked: Long,
        now: Long,
    ): List<DoseGroup> =
        data
            .checklist(localTime(now, zone))
            .filter(::reminds)
            .groupBy { DoseGroup(it.date, it.time.minutes, emptyList(), it.medication.critical, it.time.anyTime) }
            .filterValues { doses -> doses.any { dose -> alerts(dose).any { it in (checked + 1)..now } } }
            .map { (group, doses) -> group.copy(doses = doses) }

    companion object {
        /** The shortest repeat: in Doze, Android gives an app about one exact alarm every 9 minutes. */
        const val MIN_REPEAT = 10
        const val REPEAT_FOR_MS = 2 * 60 * 60 * 1000L
        const val SNOOZE_MS = 10 * 60 * 1000L

        /** The repeats to choose from, in minutes. */
        val REPEATS = listOf(10, 15, 30)

        /** How far ahead the next dose is looked for, from today or from when a later course starts. */
        private const val DAYS_AHEAD = 100L

        fun localTime(
            now: Long,
            zone: ZoneId,
        ): LocalDateTime =
            java.time.Instant
                .ofEpochMilli(now)
                .atZone(zone)
                .toLocalDateTime()
    }
}
