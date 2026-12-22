package io.github.michaelmassoni.tessera.music.data

import io.github.michaelmassoni.tessera.music.engine.SavedItem
import io.github.michaelmassoni.tessera.music.engine.SavedPosition
import io.github.michaelmassoni.tessera.music.engine.SavedQueue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class QueueStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private val dir get() = folder.root
    private val queueFile get() = File(dir, "queue.json")
    private val positionFile get() = File(dir, "queue-position.json")

    private fun queue(
        size: Int,
        index: Int = 0,
        positionMs: Long = 0,
    ) = SavedQueue(List(size) { SavedItem("$it", "content://$it", "Song $it") }, index, positionMs)

    /** What a new process would load. */
    private fun reloaded() = QueueStore(dir).load()

    @Test fun `the position is saved apart from the queue`() {
        val store = QueueStore(dir)
        store.save(queue(3, index = 1, positionMs = 500))
        store.flush()
        val written = queueFile.readText()
        store.savePosition(2, 9_000)
        store.flush()
        assertEquals(written, queueFile.readText())
        val back = reloaded()!!
        assertEquals(2, back.index)
        assertEquals(9_000, back.positionMs)
        assertEquals(3, back.items.size)
    }

    @Test fun `a queue saved by an older version loads with its position, then follows new ones`() {
        queueFile.writeText(
            """{"items":[{"id":"1","uri":"content://1","title":"A"},{"id":"2","uri":"content://2"}],"index":1,"positionMs":42000,"shuffle":true,"unshuffled":["2","1"]}""",
        )
        val store = QueueStore(dir)
        val old = store.load()!!
        assertEquals(1, old.index)
        assertEquals(42_000, old.positionMs)
        assertEquals(listOf("2", "1"), old.unshuffled)
        store.savePosition(0, 7_000)
        store.flush()
        assertEquals(0, reloaded()!!.index)
        assertEquals(7_000, reloaded()!!.positionMs)
    }

    @Test fun `a position for another queue is ignored`() {
        val store = QueueStore(dir)
        store.save(queue(2, index = 1, positionMs = 5))
        store.flush()
        positionFile.writeText(SavedPosition(queue = 1, index = 0, positionMs = 99).encode())
        assertEquals(1, reloaded()!!.index)
        assertEquals(5, reloaded()!!.positionMs)
        positionFile.writeText("{nope")
        assertEquals(5, reloaded()!!.positionMs)
    }

    @Test fun `quick saves land in order and the last one wins`() {
        val store = QueueStore(dir)
        for (i in 1..200) {
            // Large, then small: a late large write would show.
            store.save(queue(size = 401 - i))
            store.savePosition(1, i.toLong())
        }
        // Loading waits for what was asked before it.
        val same = store.load()!!
        assertEquals(201, same.items.size)
        assertEquals(200, same.positionMs)
        assertEquals(same, reloaded())
    }

    @Test fun `an empty queue removes both files`() {
        val store = QueueStore(dir)
        store.save(queue(1))
        store.savePosition(0, 10)
        store.save(null)
        store.savePosition(0, 20)
        store.flush()
        assertFalse(queueFile.exists())
        assertFalse(positionFile.exists())
        assertNull(reloaded())
    }
}
