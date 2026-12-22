package io.github.michaelmassoni.tessera.sports.data

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FollowStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private val file get() = File(folder.root, "follows.json")

    @Test fun `an unreadable file is set aside, not written over`() {
        file.writeText("""{"leagues":["afl"""")
        val store = FollowStore(file)
        assertEquals(Follows(), store.load())
        store.save(Follows(leagues = listOf("nba")))
        assertEquals(listOf("nba"), FollowStore(file).load().leagues)
        val aside = folder.root.listFiles()!!.single { it.name.startsWith("follows.json.unreadable-") }
        assertEquals("""{"leagues":["afl"""", aside.readText())
    }

    @Test fun `no file is no follows`() {
        assertEquals(Follows(), FollowStore(file).load())
        assertEquals(0, folder.root.list()!!.size)
    }
}
