package io.github.michaelmassoni.tessera.notes.sync

import io.github.michaelmassoni.tessera.notes.engine.ChecklistItem
import io.github.michaelmassoni.tessera.notes.engine.Note
import io.github.michaelmassoni.tessera.notes.engine.NoteColor
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.format.DateTimeParseException

/**
 * A note as a Markdown file on the server (docs/notes.md, Sync): what Markdown has no place for goes in
 * front matter, the title is the first heading, and checklist items are `- [ ]` lines. Files other apps
 * wrote are read too, and front matter Tessera doesn't know is kept. Pure, so it's unit tested.
 */
object NoteFile {
    private const val FENCE = "---"
    private val OURS =
        setOf("id", "title", "created", "modified", "labels", "pinned", "archived", "trashed", "color", "reminder", "images", "checklist")
    private val item = Regex("""^\s*[-*+] \[([ xX])] ?(.*)$""")
    private val strings = ListSerializer(String.serializer())

    /** [note] as text. [previous] is the file as it was, for the front matter to keep. */
    fun encode(
        note: Note,
        previous: String? = null,
    ): String {
        val title = oneLine(note.title)
        val content = note.checklist?.joinToString("\n") { "- [${if (it.checked) "x" else " "}] ${oneLine(it.text)}" } ?: note.body
        val front =
            buildList {
                add("id: ${note.id}")
                // A body that starts with a heading of its own must not become the title.
                if (title.isBlank() && content.startsWith("# ")) add("title: \"\"")
                add("created: ${Instant.ofEpochMilli(note.created)}")
                add("modified: ${Instant.ofEpochMilli(note.modified)}")
                if (note.labels.isNotEmpty()) add("labels: ${list(note.labels.sorted())}")
                if (note.pinned) add("pinned: true")
                if (note.archived) add("archived: true")
                note.trashedAt?.let { add("trashed: ${Instant.ofEpochMilli(it)}") }
                note.color?.let { add("color: ${it.name.lowercase()}") }
                note.reminderAt?.let { add("reminder: ${Instant.ofEpochMilli(it)}") }
                if (note.images.isNotEmpty()) add("images: ${list(note.images)}")
                if (note.isChecklist) add("checklist: true")
            }
        return buildString {
            appendLine(FENCE)
            (front + previous?.let(::unknown).orEmpty()).forEach { append(it).append('\n') }
            append(FENCE).append("\n\n")
            if (title.isNotBlank()) append("# ").append(title).append("\n\n")
            append(content).append('\n')
        }
    }

    /**
     * The note in [text]. What's missing comes from the file: [name] gives the title, [id] the id, [now] the
     * times. The id in the text is used unless [idTaken] says another file has it (a copy made elsewhere).
     */
    fun decode(
        text: String,
        name: String,
        id: String,
        now: Long,
        idTaken: (String) -> Boolean = { false },
    ): Note {
        val lines = text.removePrefix("").replace("\r\n", "\n").split('\n')
        val (front, rest) = split(lines)
        val keys = front.mapNotNull(::entry).toMap()
        val body = rest.dropWhile { it.isBlank() }
        val heading = body.firstOrNull()?.takeIf { it.startsWith("# ") && keys["title"] != "\"\"" }
        val title =
            when {
                heading != null -> heading.removePrefix("# ").trim()

                "title" in keys -> plain(keys.getValue("title"))

                // Tessera's own files without a heading have no title.
                "id" in keys -> ""

                else -> name.removeSuffix(".md").removeSuffix(".txt")
            }
        val contentLines = (if (heading != null) body.drop(1).let { if (it.firstOrNull()?.isBlank() == true) it.drop(1) else it } else body)
        val content = contentLines.joinToString("\n").removeSuffix("\n")
        val filled = contentLines.filter { it.isNotBlank() }
        val isChecklist = keys["checklist"] == "true" || (filled.isNotEmpty() && filled.all(item::matches))
        val modified = time(keys["modified"]) ?: now
        return Note(
            id = keys["id"]?.let(::plain)?.takeIf { ID.matches(it) && !idTaken(it) } ?: id,
            title = title,
            body = if (isChecklist) "" else content,
            // A line someone added without a box is an item too, rather than lost.
            checklist =
                if (isChecklist) {
                    filled.map { l ->
                        item.matchEntire(l)?.let { ChecklistItem(it.groupValues[2], it.groupValues[1] != " ") } ?: ChecklistItem(l.trim())
                    }
                } else {
                    null
                },
            labels = names(keys["labels"] ?: keys["tags"]).toSet(),
            pinned = keys["pinned"] == "true",
            archived = keys["archived"] == "true",
            trashedAt = time(keys["trashed"]),
            created = time(keys["created"]) ?: modified,
            modified = modified,
            color = NoteColor.entries.firstOrNull { it.name.equals(keys["color"], ignoreCase = true) },
            reminderAt = time(keys["reminder"]),
            // Names only: a path could point anywhere.
            images = names(keys["images"]).filter(IMAGE::matches),
        )
    }

    /** A file name for a new note: its title, tidied, or its first words; "(2)" and so on when it's [taken]. */
    fun fileName(
        note: Note,
        taken: Set<String>,
    ): String {
        val words =
            note.title.ifBlank {
                note.checklist?.firstOrNull { it.text.isNotBlank() }?.text
                    ?: note.body
                        .trim()
                        .lineSequence()
                        .first()
            }
        val base =
            words
                .replace(Regex("""[\p{Cntrl}\\/:*?"<>|#%]"""), " ")
                .replace(Regex("""\s+"""), " ")
                .take(NAME)
                .trim(' ', '.')
                .ifEmpty { "Note" }
        val used = taken.mapTo(mutableSetOf()) { it.lowercase() }
        return generateSequence(1) { it + 1 }.map { if (it == 1) "$base.md" else "$base ($it).md" }.first { it.lowercase() !in used }
    }

    private fun split(lines: List<String>): Pair<List<String>, List<String>> {
        if (lines.firstOrNull()?.trimEnd() != FENCE) return emptyList<String>() to lines
        val end = lines.drop(1).indexOfFirst { it.trimEnd() == FENCE }
        return if (end < 0) emptyList<String>() to lines else lines.subList(1, end + 1) to lines.drop(end + 2)
    }

    /** The front matter lines that aren't Tessera's, with the indented lines that belong to them. */
    private fun unknown(text: String): List<String> {
        var keep = false
        return split(text.replace("\r\n", "\n").split('\n')).first.filter { line ->
            entry(line)?.let { keep = it.first !in OURS && it.first != "tags" }
            keep && line.isNotBlank()
        }
    }

    private fun entry(line: String): Pair<String, String>? {
        val at = line.indexOf(':')
        if (at <= 0 || line.first().isWhitespace() || line.startsWith("-") || line.startsWith("#")) return null
        return line.take(at).trim().lowercase() to line.drop(at + 1).trim()
    }

    /** `["a", "b"]`, `[a, b]` or `a, b`. */
    private fun names(value: String?): List<String> {
        if (value.isNullOrBlank()) return emptyList()
        return try {
            Json.decodeFromString(strings, value)
        } catch (_: IllegalArgumentException) {
            value.removeSurrounding("[", "]").split(',').map { plain(it.trim()) }
        }.filter { it.isNotBlank() }
    }

    private fun list(names: Collection<String>) = Json.encodeToString(strings, names.toList())

    private fun plain(value: String): String = value.removeSurrounding("\"").removeSurrounding("'")

    private fun oneLine(text: String) = text.replace(Regex("[\r\n]+"), " ")

    private fun time(value: String?): Long? =
        try {
            value?.let { Instant.parse(plain(it)).toEpochMilli() }
        } catch (_: DateTimeParseException) {
            null
        }

    private const val NAME = 60

    // An id is also a file name on the phone.
    private val ID = Regex("[A-Za-z0-9-]{8,64}")
    private val IMAGE = Regex("[A-Za-z0-9-]+\\.(jpg|jpeg|png)")
}
