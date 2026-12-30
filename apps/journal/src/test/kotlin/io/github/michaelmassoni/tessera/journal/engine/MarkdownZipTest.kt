package io.github.michaelmassoni.tessera.journal.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class MarkdownZipTest {
    private val day = LocalDate.of(2026, 12, 22)

    private fun roundTrip(vararg entries: Entry): List<Entry> {
        val out = ByteArrayOutputStream()
        MarkdownZip.write(out, entries.toList()) { it.toByteArray() }
        return MarkdownZip.read(ByteArrayInputStream(out.toByteArray())) { name, bytes ->
            assertArrayEquals(name.toByteArray(), bytes)
            "new-$name"
        }
    }

    @Test
    fun `a page reads as Markdown`() {
        val page = MarkdownZip.page(Entry(day, "Hello.\n\nMore.", listOf("a.jpg")))
        assertEquals("---\ndate: 2026-12-22\n---\nHello.\n\nMore.\n\n![](photos/a.jpg)\n", page)
    }

    @Test
    fun `the question is beside the text, not in it`() {
        val page = MarkdownZip.page(Entry(day, "The sun.", question = "What made you smile today?"))
        assertEquals("---\ndate: 2026-12-22\nquestion: What made you smile today?\n---\nThe sun.\n", page)
    }

    @Test
    fun `pages come back as they were, with their photos under their new names`() {
        val pages =
            arrayOf(
                Entry(day, "One\n\ntwo", listOf("a.jpg", "b.png")),
                Entry(day.plusDays(1), "Only text"),
                Entry(day.plusDays(2), "My answer", question = "What: why?", highlight = "Best: lunch"),
                Entry(day.plusDays(3), photos = listOf("c.jpg")),
                Entry(day.plusDays(4), highlight = "Only a highlight"),
            )
        assertEquals(pages.map { p -> p.copy(photos = p.photos.map { "new-$it" }) }, roundTrip(*pages))
    }

    @Test
    fun `a mood from an older export is kept only when the page has nothing else`() {
        val front = "---\ndate: 2026-12-22\nmood: great\n---\n"
        assertEquals(Entry(day, "Mood: Great"), MarkdownZip.parse(day, "$front\n", emptyMap()))
        assertEquals(Entry(day, "Hello."), MarkdownZip.parse(day, "${front}Hello.\n", emptyMap()))
    }

    @Test
    fun `text that looks like Markdown's own marks stays text`() {
        val text = "---\nmood: great\n---\n![](photos/other.jpg)"
        assertEquals(listOf(Entry(day, text)), roundTrip(Entry(day, text)))
    }

    @Test
    fun `a file without front matter, from another editor, is a page`() {
        assertEquals(Entry(day, "Hello\nthere"), MarkdownZip.parse(day, "Hello\r\nthere\r\n", emptyMap()))
    }

    @Test
    fun `other files, dates that don't exist and paths out of the folder are ignored`() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            listOf("readme.md", "2026-02-30.md", "../2026-01-01.md", "photos/../key.jpg", "2026-01-02.md").forEach {
                zip.putNextEntry(ZipEntry(it))
                zip.write("x".toByteArray())
                zip.closeEntry()
            }
        }
        val kept = mutableListOf<String>()
        val pages =
            MarkdownZip.read(ByteArrayInputStream(out.toByteArray())) { name, _ ->
                kept += name
                name
            }
        assertEquals(listOf(Entry(LocalDate.of(2026, 1, 2), "x")), pages)
        assertEquals(emptyList<String>(), kept)
    }
}
