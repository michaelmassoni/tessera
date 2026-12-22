package io.github.michaelmassoni.tessera.notes.sync

import io.github.michaelmassoni.tessera.notes.engine.ChecklistItem
import io.github.michaelmassoni.tessera.notes.engine.Note
import io.github.michaelmassoni.tessera.notes.engine.NoteColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteFileTest {
    private val id = "0b6f4c1e-1111-2222-3333-444455556666"
    private val other = "99999999-1111-2222-3333-444455556666"

    private fun decode(
        text: String,
        name: String = "File.md",
        taken: Set<String> = emptySet(),
    ) = NoteFile.decode(text, name, other, now = 5_000) { it in taken }

    @Test
    fun `everything in a note comes back`() {
        val text = Note(id, "Trip: \"plans\"", "Line 1\n\n  indented\n\n", created = 1_000, modified = 2_000)
        val rich =
            text.copy(
                labels = setOf("a, b", "\"x\""),
                pinned = true,
                archived = true,
                trashedAt = 3_000,
                color = NoteColor.Teal,
                reminderAt = 4_000,
                images = listOf("abc-1.jpg"),
            )
        val list = text.copy(body = "", checklist = listOf(ChecklistItem("Milk"), ChecklistItem("", true), ChecklistItem("[x] odd", true)))
        for (note in listOf(text, rich, list, text.copy(title = ""), text.copy(title = "", body = "# Mine"), text.copy(body = "# Mine"))) {
            assertEquals(note, decode(NoteFile.encode(note)))
        }
        val empty = text.copy(body = "", checklist = emptyList())
        assertEquals(empty, decode(NoteFile.encode(empty)))
    }

    @Test
    fun `reads files other apps wrote`() {
        val plain = decode("Buy milk\r\nand bread\r\n", name = "Shopping.md")
        assertEquals(Note(other, "Shopping", "Buy milk\nand bread", created = 5_000, modified = 5_000), plain)
        val obsidian = decode("---\ntags: [home, garden]\naliases:\n  - Tomatoes\n---\n# Seeds\n\nSow in spring")
        assertEquals("Seeds" to setOf("home", "garden"), obsidian.title to obsidian.labels)
        assertEquals("Sow in spring", obsidian.body)
        assertEquals(listOf(ChecklistItem("a"), ChecklistItem("b", true)), decode("- [ ] a\n- [x] b\n").checklist)
        assertEquals("---\nno end", decode("---\nno end").body)
    }

    @Test
    fun `keeps front matter it doesn't know`() {
        val before = "---\nid: $id\naliases:\n  - Tomatoes\npinned: true\ncssclass: wide\n---\n\nText\n"
        val after = NoteFile.encode(decode(before).copy(pinned = false, body = "New"), before)
        assertTrue("aliases:\n  - Tomatoes\ncssclass: wide\n---" in after)
        assertTrue("pinned" !in after)
    }

    @Test
    fun `a copied file is a note of its own, and an id or image can't be a path`() {
        val text = NoteFile.encode(Note(id, "A", "b"))
        assertEquals(other, decode(text, taken = setOf(id)).id)
        val bad = decode("---\nid: ../../prefs/x\nimages: [\"../a.jpg\", \"b.png\"]\n---\nx")
        assertEquals(other, bad.id)
        assertEquals(listOf("b.png"), bad.images)
    }

    @Test
    fun `file names are the title, safe and not taken`() {
        assertEquals("Plan AB.md", NoteFile.fileName(Note(id, "Plan A/B?").copy(title = "Plan AB?"), emptySet()))
        assertEquals("a b.md", NoteFile.fileName(Note(id, "a/b"), emptySet()))
        assertEquals("Milk (2).md", NoteFile.fileName(Note(id, body = "Milk\neggs"), setOf("milk.md")))
        assertEquals("Note.md", NoteFile.fileName(Note(id, "..."), emptySet()))
        assertNotEquals("", NoteFile.fileName(Note(id, images = listOf("a.jpg")), emptySet()))
    }
}
