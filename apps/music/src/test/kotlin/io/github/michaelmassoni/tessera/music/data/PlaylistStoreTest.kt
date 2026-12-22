package io.github.michaelmassoni.tessera.music.data

import io.github.michaelmassoni.tessera.music.engine.Playlist
import io.github.michaelmassoni.tessera.music.engine.Playlists
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PlaylistStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private val file get() = File(folder.root, "playlists.json")

    @Test fun `quick edits all land, in order`() {
        file.writeText(Playlists.encode(listOf(Playlist(1, "Road"))))
        val store = PlaylistStore(file)
        for (i in 1L..300L) store.edit { Playlists.add(it, 1, listOf(i)) }
        val expected = listOf(Playlist(1, "Road", (1L..300L).toList()))
        assertEquals(expected, store.read())
        assertEquals(expected, PlaylistStore(file).read())
    }

    @Test fun `no file is no playlists`() = assertEquals(emptyList<Playlist>(), PlaylistStore(file).read())

    @Test fun `an unreadable file is set aside, not written over`() {
        file.writeText("[{broken")
        val store = PlaylistStore(file)
        store.edit { Playlists.create(it, "New").first }
        assertEquals(listOf("New"), store.read().map { it.name })
        val aside = folder.root.listFiles()!!.single { it.name.startsWith("playlists.json.unreadable-") }
        assertEquals("[{broken", aside.readText())
        assertTrue(file.exists())
    }
}
