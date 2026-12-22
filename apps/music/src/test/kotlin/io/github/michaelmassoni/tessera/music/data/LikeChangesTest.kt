package io.github.michaelmassoni.tessera.music.data

import io.github.michaelmassoni.tessera.music.engine.LikeChange
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.concurrent.thread

class LikeChangesTest {
    @get:Rule val folder = TemporaryFolder()

    private val file get() = File(folder.root, "likes.json")

    @Test fun `likes made at once are all kept`() {
        val likes = LikeChanges()
        (0L until 8L)
            .map { t ->
                thread { for (i in 0L until 50L) likes.update(file) { it + (t * 50 + i to LikeChange(true, i)) } }
            }.forEach { it.join() }
        val all = (0L until 400L).toSet()
        assertEquals(all, likes.flow.value?.keys)
        assertEquals(all, LikeChanges().read(file).keys)
    }

    @Test fun `an unreadable file is set aside, not written over`() {
        file.writeText("{broken")
        val likes = LikeChanges()
        likes.update(file) { it + (1L to LikeChange(true, 5)) }
        assertEquals(setOf(1L), LikeChanges().read(file).keys)
        val aside = folder.root.listFiles()!!.single { it.name.startsWith("likes.json.unreadable-") }
        assertEquals("{broken", aside.readText())
    }
}
