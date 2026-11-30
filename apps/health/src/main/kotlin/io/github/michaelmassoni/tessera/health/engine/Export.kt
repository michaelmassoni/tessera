package io.github.michaelmassoni.tessera.health.engine

import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Settings > Export: Health's own data as CSV files in a zip (habits.csv, checkins.csv,
 * measurements.csv). Health Connect's records aren't in it: Health Connect exports them itself.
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

    fun zip(data: HealthData): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            val files = listOf("habits.csv" to habits(data), "checkins.csv" to checkIns(data), "measurements.csv" to measurements(data))
            files.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        return bytes.toByteArray()
    }
}
