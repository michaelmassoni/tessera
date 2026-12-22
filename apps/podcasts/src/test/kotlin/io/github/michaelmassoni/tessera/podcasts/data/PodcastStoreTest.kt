package io.github.michaelmassoni.tessera.podcasts.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PodcastStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private val file get() = File(folder.root, "library.json")

    @Test fun `an unreadable library is set aside, not written over`() {
        file.writeText("""{"shows":[{"id":"a""")
        PodcastStore(folder.root, CoroutineScope(Dispatchers.IO)).update { it.copy(speed = 1.75f) }
        val end = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < end && !(file.exists() && "1.75" in file.readText())) Thread.sleep(5)
        assertTrue("1.75" in file.readText())
        val aside = folder.root.listFiles()!!.single { it.name.startsWith("library.json.unreadable-") }
        assertEquals("""{"shows":[{"id":"a""", aside.readText())
        assertEquals(1.75f, PodcastStore(folder.root, CoroutineScope(Dispatchers.IO)).library.value.speed)
    }
}
