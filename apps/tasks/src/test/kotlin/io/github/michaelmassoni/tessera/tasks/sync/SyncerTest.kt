package io.github.michaelmassoni.tessera.tasks.sync

import io.github.michaelmassoni.tessera.core.dav.DavKind
import io.github.michaelmassoni.tessera.core.dav.SyncException
import io.github.michaelmassoni.tessera.core.dav.SyncProblem
import io.github.michaelmassoni.tessera.core.dav.testing.FakeDav
import io.github.michaelmassoni.tessera.tasks.data.TaskData
import io.github.michaelmassoni.tessera.tasks.data.TaskStore
import io.github.michaelmassoni.tessera.tasks.engine.Task
import io.github.michaelmassoni.tessera.tasks.engine.TaskList
import io.github.michaelmassoni.tessera.tasks.engine.VTodo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.ZoneOffset

/** Tasks sync against a pretend server (RadicaleSyncTest runs it against a real one). */
class SyncerTest {
    @get:Rule
    val folder = TemporaryFolder()
    private val server = FakeDav(DavKind.CalDav)
    private val other = FakeDav(DavKind.CalDav)
    private lateinit var store: TaskStore

    @Before
    fun setUp() {
        store = TaskStore(folder.root.resolve("tasks.json"), CoroutineScope(Dispatchers.Unconfined))
        store.update {
            TaskData(
                lists =
                    listOf(
                        TaskList("L", "Home", href = server.collection),
                        TaskList("M", "Work", href = other.collection),
                    ),
            )
        }
    }

    @After
    fun tearDown() {
        server.close()
        other.close()
    }

    private fun sync() = Syncer(store, server.client(), { ZoneOffset.UTC }, { 0 }).syncAll()

    private fun assertRefused() = assertEquals(SyncProblem.Other, assertThrows(SyncException::class.java) { sync() }.problem)

    private fun todo(
        id: String,
        title: String,
    ) = VTodo.write(Task(id, "x", title), 0, ZoneOffset.UTC)

    private fun edit(
        id: String,
        change: (Task) -> Task,
    ) = store.update { d -> d.copy(tasks = d.tasks.map { if (it.id == id) change(it) else it }) }

    private fun tasks() = store.data.value.tasks

    private fun task(id: String) = tasks().single { it.id == id }

    private fun titles(list: String = "L") =
        store.data.value
            .tasksOf(list)
            .map { it.title }
            .toSet()

    @Test
    fun `a deletion the server can't do now is tried again`() {
        server.store("a.ics", todo("a", "Milk"))
        sync()
        edit("a") { it.copy(deleted = true) }
        server.refuse = { method, _ -> 503.takeIf { method == "DELETE" } }
        assertRefused()
        assertTrue(task("a").deleted)
        server.refuse = { _, _ -> null }
        sync()
        assertTrue(tasks().isEmpty())
        assertTrue(server.resources.isEmpty())
    }

    @Test
    fun `deleting wins over an edit made elsewhere`() {
        server.store("a.ics", todo("a", "Milk"))
        sync()
        edit("a") { it.copy(deleted = true) }
        server.store("a.ics", todo("a", "Oat milk"))
        sync()
        assertTrue(tasks().isEmpty())
        assertTrue(server.resources.isEmpty())
    }

    @Test
    fun `a deletion the server forbids brings the task back`() {
        server.store("a.ics", todo("a", "Milk"))
        sync()
        edit("a") { it.copy(title = "Edited", dirty = true, deleted = true) }
        server.refuse = { method, _ -> 403.takeIf { method == "DELETE" } }
        assertRefused()
        assertEquals("Milk", task("a").title)
        assertFalse(task("a").deleted || task("a").dirty)
        sync()
    }

    @Test
    fun `a read-only list keeps the edit, and the rest still syncs`() {
        server.store("a.ics", todo("a", "Milk"))
        other.store("b.ics", todo("b", "Report"))
        sync()
        edit("a") { it.copy(title = "Oat milk", dirty = true) }
        edit("b") { it.copy(title = "Long report", dirty = true) }
        server.store("c.ics", todo("c", "Bread"))
        server.requests.clear()
        server.refuse = { method, _ -> 403.takeIf { method == "PUT" } }
        assertRefused()
        assertEquals(setOf("Oat milk", "Bread"), titles())
        assertTrue(task("a").dirty)
        assertTrue(
            other.resources
                .getValue("b.ics")
                .text
                .contains("Long report"),
        )
        assertEquals("a refused task is sent once a sync", 1, server.requests("PUT").size)
        server.refuse = { _, _ -> null }
        sync()
        assertTrue(
            server.resources
                .getValue("a.ics")
                .text
                .contains("Oat milk"),
        )
    }

    @Test
    fun `a moved task leaves its old list, later if the server can't now`() {
        server.store("a.ics", todo("a", "Milk"))
        sync()
        edit("a") { it.copy(listId = "M", dirty = true) }
        server.refuse = { method, _ -> 503.takeIf { method == "DELETE" } }
        assertRefused()
        assertEquals(emptySet<String>(), titles("L"))
        assertEquals(setOf("Milk"), titles("M"))
        assertEquals(1, other.resources.size)
        server.refuse = { _, _ -> null }
        sync()
        assertTrue(server.resources.isEmpty())
        assertEquals("a", tasks().single().id)
    }

    @Test
    fun `a refused password stops at once`() {
        store.update { d -> d.copy(tasks = listOf(Task("a", "L", "Milk"), Task("b", "L", "Bread"))) }
        server.refuse = { _, _ -> 401 }
        assertEquals(SyncProblem.WrongLogin, assertThrows(SyncException::class.java) { sync() }.problem)
        assertEquals(1, server.requests.size)
        assertTrue(other.requests.isEmpty())
    }

    @Test
    fun `a task the server sent no data for comes with the next sync`() {
        server.store("a.ics", todo("a", "Milk"))
        server.store("b.ics", todo("b", "Bread"))
        server.withoutData += "a.ics"
        sync()
        assertEquals(setOf("Bread"), titles())
        server.withoutData.clear()
        sync()
        assertEquals(setOf("Milk", "Bread"), titles())
    }

    @Test
    fun `a listing in parts deletes nothing`() {
        repeat(5) { server.store("$it.ics", todo("$it", "Task $it")) }
        sync()
        assertEquals(5, titles().size)
        store.update { d -> d.copy(lists = d.lists.map { it.copy(syncToken = null) }) }
        server.pageSize = 2
        sync()
        assertEquals(5, titles().size)
    }
}
