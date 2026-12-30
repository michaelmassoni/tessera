package io.github.michaelmassoni.tessera.health.engine

import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Settings > Export: Health's own data as CSV files in a zip (habits.csv, checkins.csv,
 * measurements.csv, medications.csv, doses.csv). Health Connect's records aren't in it: Health Connect exports them itself.
 */
object Export {
    private fun cell(value: String): String =
        if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + value.replace("\"", "\"\"") + "\"" else value

    private fun row(vararg cells: Any?): String = cells.joinToString(",") { cell(it?.toString().orEmpty()) }

    private fun schedule(s: Schedule): String =
        when (s) {
            Schedule.Daily -> "daily"
            is Schedule.Weekdays -> "weekdays:" + s.days.sorted().joinToString(" ")
            is Schedule.PerWeek -> "per_week:${s.times}"
        }

    fun habits(data: HealthData): String =
        buildString {
            appendLine(row("id", "name", "schedule", "target", "reminder", "archived", "created"))
            data.habits.forEach { h ->
                val reminder = h.reminder?.let { "%02d:%02d".format(it / 60, it % 60) }
                appendLine(row(h.id, h.name, schedule(h.schedule), h.target, reminder, h.archived, LocalDate.ofEpochDay(h.created)))
            }
        }

    fun checkIns(data: HealthData): String =
        buildString {
            appendLine(row("habit_id", "habit", "date", "count", "note"))
            data.checkIns.sortedWith(compareBy({ it.day }, { it.habitId })).forEach { c ->
                appendLine(row(c.habitId, data.habit(c.habitId)?.name, LocalDate.ofEpochDay(c.day), c.count, c.note))
            }
        }

    fun measurements(data: HealthData): String =
        buildString {
            appendLine(row("measurement", "unit", "time", "value"))
            data.customEntries.sortedBy { it.time }.forEach { e ->
                val type = data.customType(e.typeId)
                val time = Instant.ofEpochMilli(e.time).atOffset(ZoneOffset.ofTotalSeconds(e.offset))
                appendLine(row(type?.name, type?.let { if (it.scale) "1-5" else it.unit }, time, e.value))
            }
        }

    private fun repeat(r: Repeat): String =
        when (r) {
            Repeat.Daily -> "daily"
            is Repeat.Weekdays -> "weekdays:" + r.days.sorted().joinToString(" ")
            is Repeat.EveryDays -> "every_days:${r.every}"
            Repeat.AsNeeded -> "as_needed"
        }

    private fun clock(minutes: Int): String = "%02d:%02d".format(java.util.Locale.ROOT, minutes / 60, minutes % 60)

    /** One row for each medication; its courses as "first..last", the last one open while it's going. */
    fun medications(
        data: MedicationData,
        today: LocalDate = LocalDate.now(),
    ): String =
        buildString {
            appendLine(
                row("id", "name", "kind", "strength", "form", "note", "schedule", "times", "courses", "reminder", "stock", "stock_unit"),
            )
            data.medications.forEach { m ->
                val times =
                    m.plan.times.joinToString("; ") {
                        (
                            if (m.asNeeded) {
                                ""
                            } else if (it.anyTime) {
                                "anyx"
                            } else {
                                clock(it.minutes) + "x"
                            }
                        ) + it.amount + " " +
                            it.unit.name.lowercase()
                    }
                val courses =
                    m.courses.joinToString(" ") { c ->
                        LocalDate.ofEpochDay(c.start).toString() + ".." +
                            c.end
                                ?.let(LocalDate::ofEpochDay)
                                ?.toString()
                                .orEmpty()
                    }
                val form = m.form.name.lowercase()
                val supply = data.supply(m, today)
                appendLine(
                    row(
                        m.id,
                        m.name,
                        m.kind.name.lowercase(),
                        m.strength,
                        form,
                        m.note,
                        repeat(m.plan.repeat),
                        times,
                        courses,
                        m.reminder.name.lowercase(),
                        supply?.left,
                        supply?.unit?.name?.lowercase(),
                    ),
                )
            }
        }

    fun doses(data: MedicationData): String =
        buildString {
            appendLine(row("medication_id", "medication", "date", "due", "status", "answered", "amount", "unit"))
            data.logs.sortedWith(compareBy({ it.day }, { it.minutes }, { it.medicationId })).forEach { l ->
                val at = Instant.ofEpochMilli(l.at).atOffset(ZoneOffset.ofTotalSeconds(l.offset))
                val name = data.medication(l.medicationId)?.name
                val status = l.status.name.lowercase()
                appendLine(
                    row(
                        l.medicationId,
                        name,
                        LocalDate.ofEpochDay(l.day),
                        if (l.anyTime) "any" else clock(l.minutes),
                        status,
                        at,
                        l.amount,
                        l.unit.name.lowercase(),
                    ),
                )
            }
        }

    fun zip(
        data: HealthData,
        medications: MedicationData,
    ): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            val files =
                listOf(
                    "habits.csv" to habits(data),
                    "checkins.csv" to checkIns(data),
                    "measurements.csv" to measurements(data),
                    "medications.csv" to medications(medications),
                    "doses.csv" to doses(medications),
                )
            files.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        return bytes.toByteArray()
    }
}
