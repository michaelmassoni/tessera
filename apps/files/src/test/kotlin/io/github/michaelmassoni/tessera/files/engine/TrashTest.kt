package io.github.michaelmassoni.tessera.files.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class TrashTest {
    @get:Rule val tmp = TemporaryFolder()

    private var time = 1_000_000L
    private var mounted = emptyList<File>()
    private val index get() = File(tmp.root, "app/trash.json")
    private val away get() = File(tmp.root, "ejected")

    /** Takes the card out: its folder is gone and it's no longer mounted. */
    private fun eject(root: File) {
        assertTrue(root.renameTo(away))
        mounted = emptyList()
    }

    private fun insert(root: File) {
        assertTrue(away.renameTo(root))
        mounted = listOf(root)
    }

    private fun setup(): Triple<File, Trash, File> {
        val root = tmp.newFolder("volume")
        mounted = listOf(root)
        val trash = Trash(index, { mounted }) { time }
        return Triple(root, trash, File(root, "Documents").apply { mkdirs() })
    }

    @Test fun `moving to the trash hides the file and restoring puts it back`() {
        val (root, trash, docs) = setup()
        val file = File(docs, "a.txt").apply { writeText("hello") }
        val items = trash.move(listOf(file)) { root }
        assertFalse(file.exists())
        assertTrue(File(root, ".Trash-tessera/.nomedia").exists())
        assertEquals("a.txt", items.single().name)
        assertEquals(5L, items.single().size)
        assertEquals(listOf(file), trash.restore(items.map { it.id }))
        assertEquals("hello", file.readText())
        assertTrue(trash.items().isEmpty())
    }

    @Test fun `restoring over a new file of the same name renames it`() {
        val (root, trash, docs) = setup()
        val file = File(docs, "a.txt").apply { writeText("old") }
        val item = trash.move(listOf(file)) { root }.single()
        file.writeText("new")
        val restored = trash.restore(listOf(item.id)).single()
        assertEquals("a (1).txt", restored.name)
        assertEquals("old", restored.readText())
        assertEquals("new", file.readText())
    }

    @Test fun `folders go whole, and delete, empty and purge remove them for good`() {
        val (root, trash, docs) = setup()
        val folder = File(docs, "Trip").apply { mkdirs() }
        File(folder, "1.jpg").writeText("12345")
        val other = File(docs, "b.txt").apply { writeText("b") }
        val (trip, b) = trash.move(listOf(folder, other)) { root }
        assertTrue(trip.isDirectory)
        assertEquals(5L, trip.size)
        trash.delete(listOf(b.id))
        assertFalse(File(b.trashedPath).exists())
        assertEquals(listOf(trip.id), trash.items().map { it.id })
        assertEquals(0, trash.purge())
        time += Trash.KEEP_MILLIS
        assertEquals(1, trash.purge())
        assertFalse(File(trip.trashedPath).exists())
        assertTrue(trash.items().isEmpty())
    }

    @Test fun `an ejected card keeps its trash, hidden until it's back`() {
        val (root, trash, docs) = setup()
        val file = File(docs, "a.txt").apply { writeText("hello") }
        val item = trash.move(listOf(file)) { root }.single()
        eject(root)
        assertEquals(0, trash.purge())
        assertEquals(listOf(item), trash.items())
        assertTrue(trash.available().isEmpty())
        assertEquals(1, trash.away())
        insert(root)
        assertEquals(listOf(item), trash.available())
        assertEquals(0, trash.away())
        assertEquals(listOf(file), trash.restore(listOf(item.id)))
        assertEquals("hello", file.readText())
    }

    @Test fun `an expired item on an ejected card is deleted once the card is back`() {
        val (root, trash, docs) = setup()
        val item = trash.move(listOf(File(docs, "a.txt").apply { writeText("a") })) { root }.single()
        eject(root)
        time += Trash.KEEP_MILLIS
        assertEquals(0, trash.purge())
        assertEquals(listOf(item), trash.items())
        insert(root)
        assertEquals(1, trash.purge())
        assertFalse(File(item.trashedPath).exists())
        assertTrue(trash.items().isEmpty())
    }

    @Test fun `deleting, emptying and restoring keep what's on an ejected card`() {
        val (root, trash, docs) = setup()
        val item = trash.move(listOf(File(docs, "a.txt").apply { writeText("a") })) { root }.single()
        eject(root)
        assertEquals(0, trash.delete(listOf(item.id)))
        assertEquals(0, trash.empty())
        assertTrue(trash.restore(listOf(item.id)).isEmpty())
        assertEquals(listOf(item), trash.items())
        assertFalse(root.exists())
    }

    @Test fun `a file removed from a mounted volume is forgotten`() {
        val (root, trash, docs) = setup()
        val item = trash.move(listOf(File(docs, "a.txt").apply { writeText("a") })) { root }.single()
        assertTrue(File(item.trashedPath).delete())
        assertEquals(1, trash.purge())
        assertTrue(trash.items().isEmpty())
    }

    @Test fun `files in the trash folder but not in the index come back into the list`() {
        val (root, trash, docs) = setup()
        val folder = File(docs, "Trip").apply { mkdirs() }
        File(folder, "1.jpg").writeText("12345")
        val file = File(docs, "a-b.txt").apply { writeText("hello") }
        val old = trash.move(listOf(folder, file)) { root }
        File(root, ".Trash-tessera/notes.txt").writeText("not ours")
        assertTrue(index.delete())
        time += Trash.KEEP_MILLIS
        assertEquals(2, trash.recover())
        assertEquals(0, trash.recover())
        // A full 30 days from now: when they were deleted isn't known.
        assertEquals(0, trash.purge())
        val found = trash.items().associateBy { it.name }
        assertEquals(setOf("Trip", "a-b.txt"), found.keys)
        assertEquals(old.map { it.id }.toSet(), found.values.map { it.id }.toSet())
        assertTrue(found.values.all { it.recovered && it.deletedAt == time })
        assertTrue(found.getValue("Trip").isDirectory)
        assertEquals(5L, found.getValue("Trip").size)
        val restored = trash.restore(listOf(found.getValue("a-b.txt").id)).single()
        assertEquals(File(root, "Download/a-b.txt"), restored)
        assertEquals("hello", restored.readText())
    }

    @Test fun `an unreadable index is set aside and its items recovered`() {
        val (root, trash, docs) = setup()
        val first = trash.move(listOf(File(docs, "a.txt").apply { writeText("a") })) { root }.single()
        index.writeText("[{\"id\":")
        val second = trash.move(listOf(File(docs, "b.txt").apply { writeText("b") })) { root }.single()
        val aside = index.parentFile!!.listFiles { f -> f.name.startsWith("trash.json.unreadable-") }!!.single()
        assertEquals("[{\"id\":", aside.readText())
        assertEquals(1, trash.recover())
        assertEquals(setOf(first.id, second.id), trash.items().map { it.id }.toSet())
    }

    @Test fun `names too long for the prefix are shortened in the trash and restored whole`() {
        val (root, trash, docs) = setup()
        val names = listOf("a".repeat(251) + ".txt", "😀".repeat(62) + "ab.jpg", "文".repeat(85))
        val files = names.map { File(docs, it).apply { writeText(it) } }
        val items = trash.move(files) { root }
        assertEquals(names, items.map { it.name })
        items.forEach { assertTrue(File(it.trashedPath).name.toByteArray().size <= 255) }
        assertTrue(items[0].trashedPath.endsWith("a.txt"))
        assertEquals(files, trash.restore(items.map { it.id }))
        files.forEach { assertEquals(it.name, it.readText()) }
    }

    @Test fun `a long name that's been reused still restores`() {
        val (root, trash, docs) = setup()
        val file = File(docs, "a".repeat(251) + ".txt").apply { writeText("old") }
        val item = trash.move(listOf(file)) { root }.single()
        file.writeText("new")
        assertEquals("old", trash.restore(listOf(item.id)).single().readText())
        assertEquals("new", file.readText())
    }
}
