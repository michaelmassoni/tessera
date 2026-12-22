package io.github.michaelmassoni.tessera.feeds.data

import io.github.michaelmassoni.tessera.feeds.engine.Folder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FeedStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private val file get() = File(folder.root, "feeds.json")

    private fun store() = FeedStore(file, CoroutineScope(Dispatchers.IO))

    private fun FeedStore.addFolder(id: String) = update { d -> d.copy(folders = d.folders + Folder(id, id)) }

    private fun awaitSaved(text: String) {
        val end = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < end && !(file.exists() && text in file.readText())) Thread.sleep(5)
        assertTrue(file.readText(), text in file.readText())
    }

    @Test fun `an unreadable file is set aside, not written over`() {
        file.writeText("""{"feeds":[{"id":"a""")
        store().addFolder("new")
        awaitSaved("new")
        val aside = folder.root.listFiles()!!.single { it.name.startsWith("feeds.json.unreadable-") }
        assertEquals("""{"feeds":[{"id":"a""", aside.readText())
    }

    @Test fun `changes made before the file is read wait for it, and count as changes`() {
        file.writeText("""{"folders":[{"id":"a","title":"News"}]}""")
        // Nothing launched here runs, so only what asks for the feeds reads them.
        val store = FeedStore(file, CoroutineScope(Job().apply { cancel() }))
        assertFalse(store.loaded.value)
        store.addFolder("new")
        assertEquals(
            listOf("a", "new"),
            store.data.value.folders
                .map { it.id },
        )
        assertEquals(listOf("a", "new"), runBlocking { store.updates.first() }.folders.map { it.id })
        runBlocking { store.awaitLoaded() }
        assertTrue(store.loaded.value)
    }

    @Test fun `a file from an earlier version loads, and quick changes are all saved`() {
        file.writeText("""{"folders":[{"id":"a","title":"News"}]}""")
        val store = store()
        for (i in 1..100) store.addFolder("folder$i")
        awaitSaved("folder100")
        val again = store().data.value.folders
        assertEquals(101, again.size)
        assertEquals("News", again.first().title)
    }
}
