package io.github.michaelmassoni.tessera.weather.data

import io.github.michaelmassoni.tessera.weather.engine.Place
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PlaceStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private val file get() = File(folder.root, "places.json")

    @Test fun `an unreadable file is set aside, not written over`() {
        file.writeText("""[{"id":7,"name":"Hob""")
        val store = PlaceStore(file)
        assertEquals(emptyList<Place>(), store.load())
        val place = Place(1, "Melbourne", latitude = -37.8, longitude = 145.0)
        store.save(listOf(place))
        assertEquals(listOf(place), PlaceStore(file).load())
        val aside = folder.root.listFiles()!!.single { it.name.startsWith("places.json.unreadable-") }
        assertEquals("""[{"id":7,"name":"Hob""", aside.readText())
    }

    @Test fun `no file is no places`() {
        assertEquals(emptyList<Place>(), PlaceStore(file).load())
        assertEquals(0, folder.root.list()!!.size)
    }
}
