package io.github.michaelmassoni.tessera.tasks.data

import io.github.michaelmassoni.tessera.tasks.engine.TaskList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class TaskStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private val file get() = File(folder.root, "tasks.json")

    private fun store() = TaskStore(file, CoroutineScope(Dispatchers.IO))

    private fun TaskStore.addList(id: String) = update { d -> d.copy(lists = d.lists + TaskList(id, id)) }

    private fun awaitSaved(text: String) {
        val end = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < end && !(file.exists() && text in file.readText())) Thread.sleep(5)
        assertTrue(file.readText(), text in file.readText())
    }

    @Test fun `an unreadable file is set aside, not written over`() {
        file.writeText("""{"lists":[{"id":"a","name":"Shop""")
        store().addList("new")
        awaitSaved("new")
        val aside = folder.root.listFiles()!!.single { it.name.startsWith("tasks.json.unreadable-") }
        assertEquals("""{"lists":[{"id":"a","name":"Shop""", aside.readText())
    }

    @Test fun `changes made before the file is read wait for it, and count as changes`() {
        file.writeText("""{"lists":[{"id":"a","name":"Shopping"}]}""")
        // Nothing launched here runs, so only what asks for the tasks reads them.
        val store = TaskStore(file, CoroutineScope(Job().apply { cancel() }))
        assertFalse(store.loaded.value)
        store.addList("new")
        assertEquals(
            listOf("a", "new"),
            store.data.value.lists
                .map { it.id },
        )
        assertEquals(listOf("a", "new"), runBlocking { store.updates.first() }.lists.map { it.id })
        runBlocking { store.awaitLoaded() }
        assertTrue(store.loaded.value)
    }

    @Test fun `what was loaded isn't a change`() {
        val store = store()
        runBlocking {
            store.awaitLoaded()
            assertNull(withTimeoutOrNull(200) { store.updates.first() })
        }
    }

    @Test fun `a file that can't be read now is left alone`() {
        // A folder in its place exists, but reading it fails.
        file.mkdirs()
        val store = store()
        store.addList("new")
        Thread.sleep(200)
        assertTrue(file.isDirectory)
        assertEquals(1, folder.root.list()!!.size)
        assertEquals(
            "new",
            store.data.value.lists
                .last()
                .id,
        )
    }

    @Test fun `a file from an earlier version loads, and quick changes are all saved`() {
        file.writeText("""{"lists":[{"id":"a","name":"Shopping"}],"tasks":[{"id":"t","listId":"a","title":"Milk","createdAt":1}]}""")
        val store = store()
        for (i in 1..100) store.addList("list$i")
        assertEquals(
            "Milk",
            store.data.value
                .task("t")
                ?.title,
        )
        awaitSaved("list100")
        val again = store().data.value
        assertEquals(101, again.lists.size)
        assertEquals("Milk", again.task("t")?.title)
    }
}
