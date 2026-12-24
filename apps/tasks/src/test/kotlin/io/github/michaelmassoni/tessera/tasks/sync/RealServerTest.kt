package io.github.michaelmassoni.tessera.tasks.sync

import io.github.michaelmassoni.tessera.core.dav.testing.RealServer
import io.github.michaelmassoni.tessera.tasks.data.TaskData
import io.github.michaelmassoni.tessera.tasks.data.TaskStore
import io.github.michaelmassoni.tessera.tasks.engine.Due
import io.github.michaelmassoni.tessera.tasks.engine.Repeat
import io.github.michaelmassoni.tessera.tasks.engine.Task
import io.github.michaelmassoni.tessera.tasks.engine.TaskList
import io.github.michaelmassoni.tessera.tasks.engine.TaskOps
import io.github.michaelmassoni.tessera.tasks.engine.VTodo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.time.ZoneId

/** Sync against real servers (scripts/dav-servers.sh). */
class RealServerTest {
    private val zone = ZoneId.of("Australia/Melbourne")

    @Test
    fun `round trips with a real server`() = RealServer.each { server -> server.withCalendar("VTODO") { roundTrip(server, it) } }

    private fun roundTrip(
        server: RealServer,
        collection: String,
    ) {
        val client = server.client

        // Another client's task in the list.
        val theirs = Task("their-task", "x", "From Tasks.org", due = Due("2026-11-23", "08:00"), repeat = Repeat(Repeat.Frequency.Daily))
        assertEquals(201, client.put("${collection}their-task.ics", VTodo.write(theirs, 0, zone), null).code)

        val file = Files.createTempFile("tasks", ".json").toFile().apply { delete() }
        val store = TaskStore(file, CoroutineScope(Dispatchers.Unconfined))
        store.update { TaskData(lists = listOf(TaskList("L", "Integration", href = collection))) }
        val syncer = Syncer(store, client, { zone })

        // Pull: the other client's task arrives.
        syncer.sync("L")
        val pulled = store.data.value.task("their-task")
        assertNotNull(pulled)
        assertEquals("From Tasks.org", pulled!!.title)
        assertFalse(pulled.dirty)

        // Push: a new task goes up.
        store.update { d -> d.copy(tasks = d.tasks + Task("mine", "L", "Buy milk", createdAt = 1)) }
        syncer.sync("L")
        assertEquals(2, client.etags(collection).size)
        assertFalse(
            store.data.value
                .task("mine")!!
                .dirty,
        )

        // Both sides change the same task: each keeps its field.
        val serverCopy = store.data.value.task("mine")!!
        client.put(serverCopy.href!!, VTodo.write(serverCopy.copy(notes = "Oat"), 2, zone), serverCopy.etag)
        store.update { d -> d.copy(tasks = d.tasks.map { if (it.id == "mine") it.copy(title = "Buy milk!", dirty = true) else it }) }
        syncer.sync("L")
        val merged = store.data.value.task("mine")!!
        assertEquals("Buy milk!", merged.title)
        assertEquals("Oat", merged.notes)
        assertFalse(merged.dirty)
        val onServer = client.fetch(collection, listOf(merged.href!!)).single().data!!
        assertTrue(onServer, onServer.contains("SUMMARY:Buy milk!") && onServer.contains("DESCRIPTION:Oat"))

        // Ticking the daily task here moves it on the server.
        store.update { d ->
            d.copy(
                tasks =
                    d.tasks.map {
                        if (it.id ==
                            "their-task"
                        ) {
                            TaskOps.complete(it, 1_795_400_000_000, zone)
                        } else {
                            it
                        }
                    },
            )
        }
        syncer.sync("L")
        val moved =
            client
                .fetch(
                    collection,
                    listOf(
                        store.data.value
                            .task("their-task")!!
                            .href!!,
                    ),
                ).single()
                .data!!
        assertTrue(moved, moved.contains("DUE:20261124T080000") && moved.contains("STATUS:NEEDS-ACTION"))

        // Deleted here: gone there. Deleted there: gone here.
        store.update { d -> d.copy(tasks = d.tasks.map { if (it.id == "mine") it.copy(deleted = true) else it }) }
        syncer.sync("L")
        assertEquals(1, client.etags(collection).size)
        val their = store.data.value.task("their-task")!!
        client.delete(their.href!!, null)
        syncer.sync("L")
        assertTrue(
            store.data.value.tasks
                .isEmpty(),
        )

        file.delete()
    }
}
