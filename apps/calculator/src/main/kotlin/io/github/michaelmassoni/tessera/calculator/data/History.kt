package io.github.michaelmassoni.tessera.calculator.data

import io.github.michaelmassoni.tessera.core.settings.DataFile
import java.io.File

data class HistoryEntry(
    val expression: String,
    val result: String,
    val timestampMillis: Long,
)

/**
 * Calculation history stored as one tab-separated line per entry (newest first) in a private
 * file ([DataFile]). Corrupt lines are skipped instead of failing the whole load; a file without a
 * single good line is set aside.
 */
class HistoryStore(
    file: File,
) {
    private val disk = DataFile(file)

    fun load(): List<HistoryEntry> = disk.readOrNull(::decode).orEmpty()

    /** If it fails, the next entry saves everything again. */
    fun save(entries: List<HistoryEntry>) {
        val lines = entries.take(MAX_ENTRIES).joinToString(separator = "") { "${it.timestampMillis}\t${it.expression}\t${it.result}\n" }
        val _ = disk.tryWrite(lines)
    }

    private fun decode(text: String): List<HistoryEntry> {
        val entries = text.lines().mapNotNull(::parse).take(MAX_ENTRIES)
        require(entries.isNotEmpty() || text.isBlank()) { "No history in it" }
        return entries
    }

    private fun parse(line: String): HistoryEntry? {
        val parts = line.split('\t')
        if (parts.size != 3) return null
        val time = parts[0].toLongOrNull() ?: return null
        if (parts[1].isEmpty() || parts[2].isEmpty()) return null
        return HistoryEntry(expression = parts[1], result = parts[2], timestampMillis = time)
    }

    companion object {
        const val MAX_ENTRIES = 100

        /** Adds [entry] at the top, dropping the oldest entries beyond [MAX_ENTRIES]. */
        fun prepend(
            entries: List<HistoryEntry>,
            entry: HistoryEntry,
        ): List<HistoryEntry> = (listOf(entry) + entries).take(MAX_ENTRIES)
    }
}
