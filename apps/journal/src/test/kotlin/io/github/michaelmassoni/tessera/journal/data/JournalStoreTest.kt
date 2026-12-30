package io.github.michaelmassoni.tessera.journal.data

import io.github.michaelmassoni.tessera.journal.engine.Entry
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate

class JournalStoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private val dir get() = File(tmp.root, "journal")
    private val day = LocalDate.of(2026, 12, 22)

    /** A phone's Keystore: another phone's can't open what this one sealed. */
    private class Phone(
        val name: String = "phone",
    ) : KeySeal {
        override fun seal(secret: String) = "$name:$secret"

        override fun open(sealed: String) = sealed.removePrefix("$name:").takeIf { it != sealed }
    }

    private fun store(
        phone: Phone = Phone(),
        at: File = dir,
    ) = JournalStore(at, phone, now = { 5 }).apply { load() }

    private fun JournalStore.entries() = (state.value as JournalState.Ready).entries

    private fun JournalStore.write(
        text: String,
        date: LocalDate = day,
    ) = assertTrue(update(date) { it.copy(text = text) })

    private fun page(date: LocalDate = day) = File(dir, "entries/$date")

    @Test
    fun `pages survive a reload`() {
        val store = store()
        assertTrue(store.update(day) { it.copy(text = "Hello", question = "Why?", highlight = "Lunch") })
        store.write("Before", day.minusDays(1))
        val again = store()
        assertEquals(Entry(day, "Hello", created = 5, modified = 5, question = "Why?", highlight = "Lunch"), again.entries()[day])
        assertEquals(2, again.entries().size)
        assertTrue(again.hasPage(day))
    }

    @Test
    fun `nothing readable reaches the disk`() {
        val store = store()
        store.write("Something private")
        store.addPhoto("picture".toByteArray(), png = false)
        dir.walkTopDown().filter { it.isFile }.forEach { file ->
            assertFalse(file.name, "private" in file.readText() || "picture" in file.readText())
        }
    }

    @Test
    fun `an emptied page is deleted`() {
        val store = store()
        store.write("Hello")
        store.write("  ")
        assertTrue(store.entries().isEmpty())
        assertFalse(page().exists())
        assertFalse(store.hasPage(day))
    }

    @Test
    fun `without its key the journal stays shut, and nothing is written`() {
        store().write("Hello")
        val before = page().readText()

        fun check(store: JournalStore) {
            assertEquals(JournalState.Unreadable, store.state.value)
            assertFalse(store.update(day) { it.copy(text = "Other") })
            assertNull(store.addPhoto(ByteArray(3), png = false))
            assertEquals(before, page().readText())
        }
        // The Keystore's key is gone.
        check(store(Phone("other")))
        // The journal's own is.
        File(dir, "key").delete()
        check(store())
        assertFalse(File(dir, "key").exists())
    }

    @Test
    fun `a damaged page is set aside, the others stay, and photos aren't tidied away`() {
        val store = store()
        val photo = store.addPhoto("picture".toByteArray(), png = false)!!
        store.update(day) { it.copy(photos = listOf(photo)) }
        store.write("Fine", day.minusDays(1))
        page().writeText("nonsense")
        val again = store()
        assertEquals(setOf(day.minusDays(1)), again.entries().keys)
        assertTrue(page().parentFile!!.list()!!.any { it.startsWith("$day.unreadable-") })
        assertTrue(File(dir, "photos/$photo").exists())
        assertTrue(File(dir, "photos/$photo").exists().also { store() })
    }

    @Test
    fun `one page's file can't stand in for another's`() {
        val store = store()
        store.write("Today")
        page().copyTo(page(day.minusDays(1)))
        assertEquals(setOf(day), store().entries().keys)
    }

    @Test
    fun `photos no page uses go at the next start`() {
        val store = store()
        val kept = store.addPhoto("a".toByteArray(), png = false)!!
        val removed = store.addPhoto("b".toByteArray(), png = true)!!
        store.update(day) { it.copy(photos = listOf(kept, removed)) }
        store.update(day) { it.copy(photos = listOf(kept)) }
        // Still there for Undo.
        assertNotNull(store.photo(removed))
        val again = store()
        assertNull(again.photo(removed))
        assertArrayEquals("a".toByteArray(), again.photo(kept))
        assertNull(again.photo("../key"))
    }

    @Test
    fun `a backup opens on another phone and replaces what's there`() {
        val store = store()
        val photo = store.addPhoto("picture".toByteArray(), png = false)!!
        store.update(day) { it.copy(text = "Hello", photos = listOf(photo)) }
        val copy = tmp.newFolder("portable")
        store.exportTo(copy)

        val other = File(tmp.root, "other")
        val there = store(Phone("other"), other)
        there.write("Mine", day.minusDays(1))
        there.importFrom(copy)
        for (s in listOf(there, store(Phone("other"), other))) {
            assertEquals(mapOf(day to "Hello"), s.entries().mapValues { it.value.text })
            assertArrayEquals("picture".toByteArray(), s.photo(photo))
        }
        there.write("Goes on")
        assertEquals("Goes on", store(Phone("other"), other).entries()[day]!!.text)
        assertEquals(setOf("journal", "other", "portable"), tmp.root.list()!!.toSet())
    }

    @Test
    fun `a restore brings back a journal whose key is gone`() {
        val copy = tmp.newFolder("portable")
        store().apply { write("Hello") }.exportTo(copy)
        val locked = store(Phone("new"))
        locked.importFrom(copy)
        assertEquals("Hello", locked.entries()[day]!!.text)
    }

    @Test
    fun `a day with only a mood, from before they were removed, keeps it as text`() {
        val old = tmp.newFolder("old")
        File(old, "journal").writeText("1")
        val pages = File(old, "entries").apply { mkdirs() }
        File(pages, "$day").writeText("""{"version":1,"text":"","mood":4,"created":5,"modified":5}""")
        File(pages, "${day.minusDays(1)}").writeText("""{"version":1,"text":"Hello","mood":1}""")
        store().importFrom(old)
        val entries = store().entries()
        assertEquals(Entry(day, "Mood: Good", created = 5, modified = 5), entries[day])
        assertEquals("Hello", entries[day.minusDays(1)]!!.text)
    }

    @Test
    fun `a question in an older page's text moves out of it, one typed since doesn't`() {
        val old = tmp.newFolder("old")
        File(old, "journal").writeText("1")
        val pages = File(old, "entries").apply { mkdirs() }
        val texts = listOf("Why?\\nBecause.", "Why?\\n", "Who?\\nMe.")
        texts.forEachIndexed { i, text -> File(pages, "${day.minusDays(i.toLong())}").writeText("""{"version":1,"text":"$text"}""") }

        fun open() = JournalStore(dir, Phone(), now = { 5 }, questions = { setOf("Why?") }).apply { load() }
        open().importFrom(old)
        val store = open()
        assertEquals(Entry(day, "Because.", question = "Why?"), store.entries()[day])
        assertEquals(Entry(day.minusDays(1), "Why?\n"), store.entries()[day.minusDays(1)])
        assertEquals(Entry(day.minusDays(2), "Who?\nMe."), store.entries()[day.minusDays(2)])
        store.write("Why?\nI typed it.", day.minusDays(3))
        assertEquals("Why?\nI typed it.", open().entries()[day.minusDays(3)]!!.text)
    }

    @Test
    fun `an unanswered question isn't a page`() {
        val store = store()
        assertTrue(store.update(day) { it.copy(question = "Why?") })
        assertFalse(store.hasPage(day))
    }

    @Test
    fun `an empty journal's backup empties it, one without a journal doesn't`() {
        val empty = tmp.newFolder("empty")
        JournalStore(File(tmp.root, "blank"), Phone()).exportTo(empty)
        val store = store()
        store.write("Hello")
        store.importFrom(tmp.newFolder("nothing"))
        assertEquals(1, store.entries().size)
        store.importFrom(empty)
        assertEquals(0, store().entries().size)
    }

    @Test
    fun `a restore cut off halfway leaves the old journal`() {
        store().write("Hello")
        // Ended after the old one was moved away, before the new one was in place.
        dir.renameTo(File(tmp.root, "journal.old"))
        File(tmp.root, "journal.new/entries").mkdirs()
        assertEquals("Hello", store().entries()[day]!!.text)
        assertEquals(listOf("journal"), tmp.root.list()!!.toList())
    }
}
