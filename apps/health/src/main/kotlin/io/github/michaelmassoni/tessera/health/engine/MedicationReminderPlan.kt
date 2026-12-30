package io.github.michaelmassoni.tessera.health.engine

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** The doses due at one time, which share a notification. */
data class DoseGroup(
    val date: LocalDate,
    val minutes: Int,
    val doses: List<Dose>,
) {
    /** The same for the same day and time, so a notification is replaced rather than added. */
    val id: String get() = "${date.toEpochDay()}@$minutes"
    val time: LocalTime get() = LocalTime.of(minutes / 60, minutes % 60)
}

/** When medications remind (docs/health.md, Medications, Reminders). Times are epoch ms. */
object MedicationReminderPlan {
    /** How far ahead the next dose is looked for, from today or from when a later course starts. */
    private const val DAYS_AHEAD = 100L

    private fun Dose.at(zone: ZoneId): Long = due.atZone(zone).toInstant().toEpochMilli()

    /** The next dose to remind of after [now], or null. */
    fun next(
        data: MedicationData,
        now: Long,
        zone: ZoneId,
    ): Long? {
        val today = localTime(now, zone).toLocalDate()
        return data.medications
            .filter { it.reminder != ReminderLevel.Off }
            .mapNotNull { next(data, it, today, now, zone) }
            .minOrNull()
    }

    private fun next(
        data: MedicationData,
        medication: Medication,
        today: LocalDate,
        now: Long,
        zone: ZoneId,
    ): Long? {
        val start = medication.courses.filter { it.goingOn(today.toEpochDay()) }.minOfOrNull { it.start } ?: return null
        val from = maxOf(today, LocalDate.ofEpochDay(start))
        return (0..DAYS_AHEAD).firstNotNullOfOrNull { ahead ->
            data
                .doses(medication, from.plusDays(ahead))
                .filter { it.log == null }
                .map { it.at(zone) }
                .filter { it > now }
                .minOrNull()
        }
    }

    /**
     * What to remind of at [now]: unanswered doses that came due after [checked], when reminders
     * were last looked at (so one missed while the phone was off is still shown), while they're on
     * the checklist.
     */
    fun due(
        data: MedicationData,
        checked: Long,
        now: Long,
        zone: ZoneId,
    ): List<DoseGroup> =
        data
            .checklist(localTime(now, zone))
            .filter { it.log == null && it.medication.reminder != ReminderLevel.Off && it.at(zone) in (checked + 1)..now }
            .groupBy { it.date to it.time.minutes }
            .map { (at, doses) -> DoseGroup(at.first, at.second, doses) }

    fun localTime(
        now: Long,
        zone: ZoneId,
    ): LocalDateTime =
        java.time.Instant
            .ofEpochMilli(now)
            .atZone(zone)
            .toLocalDateTime()
}
