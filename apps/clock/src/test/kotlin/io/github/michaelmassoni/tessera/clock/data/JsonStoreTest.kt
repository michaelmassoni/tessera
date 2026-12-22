package io.github.michaelmassoni.tessera.clock.data

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class JsonStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private val file get() = File(folder.root, "cities.json")

    private fun store() = JsonStore(file, ListSerializer(String.serializer()), emptyList())

    @Test fun `every unreadable file is set aside, not only the last one`() {
        for (broken in listOf("[\"Australia/Mel", "[\"Asia/Tok")) {
            file.writeText(broken)
            store().update { it + "Europe/Paris" }
            assertEquals(listOf("Europe/Paris"), store().value)
        }
        val kept =
            folder.root
                .listFiles()!!
                .filter { it.name.startsWith("cities.json.unreadable-") }
                .map { it.readText() }
        assertEquals(setOf("[\"Australia/Mel", "[\"Asia/Tok"), kept.toSet())
    }

    @Test fun `a file that can't be read now is left alone, and changes still apply`() {
        // A folder in its place: reading and writing it both fail.
        file.mkdirs()
        File(file, "inside").writeText("x")
        val store = store()
        store.update { it + "Europe/Paris" }
        assertEquals(listOf("Europe/Paris"), store.value)
        assertEquals("x", File(file, "inside").readText())
    }
}
