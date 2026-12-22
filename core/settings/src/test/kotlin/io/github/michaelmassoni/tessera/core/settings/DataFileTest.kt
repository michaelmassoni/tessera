package io.github.michaelmassoni.tessera.core.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread

class DataFileTest {
    @get:Rule val folder = TemporaryFolder()

    private val file get() = File(folder.root, "data.json")

    private fun names() = folder.root.list()!!.sorted()

    /** Stands in for a JSON decoder: `[…]` or it throws. */
    private fun decode(text: String): String {
        require(text.startsWith("[") && text.endsWith("]")) { "not data" }
        return text
    }

    @Test fun `writes, replaces and reads back, leaving nothing else`() {
        val data = DataFile(File(folder.root, "new/data.json"))
        data.write("[one]")
        data.write("[two ünï]", sync = false)
        assertEquals("[two ünï]", data.read(::decode))
        assertEquals(listOf("data.json"), File(folder.root, "new").list()!!.toList())
    }

    @Test fun `no file is null, and can be written`() {
        val data = DataFile(file)
        assertNull(data.read(::decode))
        data.write("[x]")
        assertEquals("[x]", file.readText())
    }

    @Test fun `a file that can't be decoded survives the next save`() {
        file.writeText("[cut o")
        val data = DataFile(file)
        assertFalse(data.wasSetAside())
        assertNull(data.read(::decode))
        data.write("[new]")
        assertEquals("[new]", file.readText())
        assertTrue(data.wasSetAside())
        val aside = folder.root.listFiles()!!.single { it.name.startsWith("data.json.unreadable-") }
        assertEquals("[cut o", aside.readText())
    }

    @Test fun `files set aside at the same moment are all kept`() {
        repeat(5) {
            file.writeText("broken $it")
            assertNull(DataFile(file).read(::decode))
        }
        assertEquals(
            (0..4).map { "broken $it" }.toSet(),
            folder.root
                .listFiles()!!
                .map { it.readText() }
                .toSet(),
        )
    }

    @Test fun `a file from a newer version is neither set aside nor written over`() {
        file.writeText("[from the future]")
        val data = DataFile(file)
        assertNull(data.readOrNull<String> { throw NewerDataException("data.json") })
        assertThrows(IOException::class.java) { data.write("[]") }
        assertThrows(IOException::class.java) { data.delete() }
        assertFalse(data.tryWrite("[]"))
        assertEquals("[from the future]", file.readText())
        assertEquals(listOf("data.json"), names())
        // Once it reads, it can be written again.
        assertEquals("[from the future]", data.read(::decode))
        assertTrue(data.tryWrite("[]"))
    }

    @Test fun `a file that can't be read now is left alone`() {
        // A folder in its place exists, but reading it fails.
        file.mkdirs()
        val data = DataFile(file)
        assertThrows(IOException::class.java) { data.read(::decode) }
        assertNull(data.readOrNull(::decode))
        assertFalse(data.tryWrite("[]"))
        assertEquals(listOf("data.json"), names())
    }

    @Test fun `a failed write leaves the old file as it was`() {
        file.writeText("[old]")
        // The temporary file can't be made.
        val blocked = File(folder.root, "data.json.tmp").apply { mkdirs() }
        File(blocked, "in the way").createNewFile()
        assertThrows(IOException::class.java) { DataFile(file).write("[new]") }
        assertEquals("[old]", file.readText())
    }

    @Test fun `a failed rename leaves no temporary file`() {
        file.mkdirs()
        File(file, "in the way").createNewFile()
        assertThrows(IOException::class.java) { DataFile(file).write("[new]") }
        assertEquals(listOf("data.json"), names())
    }

    @Test fun `two writers never share a temporary file`() {
        val texts = (0 until 8).map { n -> "[" + "$n".repeat(20_000) + "]" }
        file.writeText(texts[0])
        val writers = texts.map { text -> thread { repeat(40) { DataFile(file).write(text, sync = false) } } }
        while (writers.any { it.isAlive }) assertTrue(DataFile(file).read(::decode) in texts)
        writers.forEach { it.join() }
        assertTrue(file.readText() in texts)
        assertEquals(listOf("data.json"), names())
    }

    @Test fun `a temporary file left by a crash is used again`() {
        File(folder.root, "data.json.tmp").writeText("[half")
        DataFile(file).write("[x]")
        assertEquals(listOf("data.json"), names())
    }
}
