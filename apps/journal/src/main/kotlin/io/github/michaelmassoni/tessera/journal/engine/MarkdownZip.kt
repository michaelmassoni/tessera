package io.github.michaelmassoni.tessera.journal.engine

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * The export: a zip with a Markdown file for each page (`2026-12-22.md`) and the photos beside them
 * in `photos/`, so it reads in any editor. The date, highlight and question are in front matter; the
 * photos are linked at the end of the page.
 */
object MarkdownZip {
    private const val PHOTOS = "photos/"
    private const val MAX_FILE = 64 * 1024 * 1024
    private val PAGE = Regex("(\\d{4}-\\d{2}-\\d{2})\\.md")
    private val FRONT = Regex("\\A---\\n(.*?\\n)?---\\n", RegexOption.DOT_MATCHES_ALL)
    private val LINK = Regex("!\\[]\\(photos/([^)/]+)\\)")

    /** Writes [entries], and the photos [photo] can read (null: it's gone, and left out). */
    fun write(
        out: OutputStream,
        entries: Collection<Entry>,
        photo: (String) -> ByteArray?,
    ) {
        ZipOutputStream(out).use { zip ->
            entries.sortedBy { it.date }.forEach { entry ->
                val photos = entry.photos.mapNotNull { name -> photo(name)?.let { name to it } }
                zip.putNextEntry(ZipEntry("${entry.date}.md"))
                zip.write(page(entry.copy(photos = photos.map { it.first })).toByteArray())
                zip.closeEntry()
                photos.forEach { (name, bytes) ->
                    zip.putNextEntry(ZipEntry(PHOTOS + name))
                    zip.write(bytes)
                    zip.closeEntry()
                }
            }
        }
    }

    /**
     * The pages in a zip like [write]'s, in the order of their dates. Each photo goes to [keep] as it's
     * read, which returns the name it's kept under, or null if it can't be. Other files are ignored.
     */
    fun read(
        input: InputStream,
        keep: (name: String, bytes: ByteArray) -> String?,
    ): List<Entry> {
        val pages = mutableMapOf<LocalDate, String>()
        val photos = mutableMapOf<String, String>()
        ZipInputStream(input).use { zip ->
            while (true) {
                val file = zip.nextEntry ?: break
                val date = PAGE.matchEntire(file.name)?.let { m -> runCatching { LocalDate.parse(m.groupValues[1]) }.getOrNull() }
                val photo = file.name.removePrefix(PHOTOS).takeIf { file.name.startsWith(PHOTOS) && Photos.isName(it) }
                when {
                    date != null -> pages[date] = zip.readFile().decodeToString()
                    photo != null -> keep(photo, zip.readFile())?.let { photos[photo] = it }
                }
            }
        }
        return pages.toSortedMap().map { (date, text) -> parse(date, text, photos) }.filterNot { it.isEmpty }
    }

    internal fun page(entry: Entry): String =
        buildString {
            append("---\ndate: ${entry.date}\n")
            if (entry.highlight.isNotBlank()) append("highlight: ${entry.highlight}\n")
            entry.question?.let { append("question: $it\n") }
            append("---\n")
            append(entry.text)
            if (entry.photos.isNotEmpty()) {
                append("\n\n")
                append(entry.photos.joinToString("\n") { "![]($PHOTOS$it)" })
            }
            append("\n")
        }

    /** [photos] maps a photo's name in the zip to the one it's kept under; links to others stay text. */
    internal fun parse(
        date: LocalDate,
        file: String,
        photos: Map<String, String>,
    ): Entry {
        val text = file.replace("\r\n", "\n")
        val front = FRONT.find(text)

        fun field(name: String) =
            front
                ?.value
                ?.lineSequence()
                ?.firstOrNull { it.startsWith("$name:") }
                ?.substringAfter(':')
                ?.trim()
                ?.ifEmpty { null }
        val lines = text.substring(front?.value?.length ?: 0).trimEnd().lines()
        val links = lines.takeLastWhile { line -> LINK.matchEntire(line)?.let { it.groupValues[1] in photos } == true }
        val entry =
            Entry(
                date = date,
                text =
                    lines
                        .dropLast(
                            links.size,
                        ).joinToString("\n")
                        .let { if (links.isEmpty()) it else it.removeSuffix("\n\n").removeSuffix("\n") },
                photos = links.map { photos.getValue(LINK.matchEntire(it)!!.groupValues[1]) },
                question = field("question"),
                highlight = field("highlight").orEmpty(),
            )
        return OldMood.keep(entry, field("mood"))
    }

    private fun InputStream.readFile(): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = read(buffer)
            if (n < 0) return out.toByteArray()
            out.write(buffer, 0, n)
            if (out.size() > MAX_FILE) throw IOException("A file in the zip is too big")
        }
    }
}
