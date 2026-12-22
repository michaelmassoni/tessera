package io.github.michaelmassoni.tessera.core.settings

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.random.Random

class EncryptedBackupTest {
    private val key = BackupKey.of("correct horse", iterations = 10)

    private fun seal(data: ByteArray): ByteArray =
        ByteArrayOutputStream().also { out -> EncryptedBackup.output(out, key).use { it.write(data) } }.toByteArray()

    private fun open(
        file: ByteArray,
        password: String = "correct horse",
    ) = EncryptedBackup.input(file.inputStream(), password).use { it.readBytes() }

    @Test
    fun `every size comes back, around the edges of a chunk too`() {
        for (size in listOf(0, 1, CHUNK - 1, CHUNK, CHUNK + 1, 2 * CHUNK, 3 * CHUNK + 7)) {
            val data = Random(size).nextBytes(size)
            assertArrayEquals(data, open(seal(data)))
        }
    }

    @Test
    fun `writing in small pieces gives the same backup`() {
        val data = Random(1).nextBytes(CHUNK + 500)
        val out = ByteArrayOutputStream()
        EncryptedBackup.output(out, key).use { sealed -> data.toList().chunked(777).forEach { sealed.write(it.toByteArray()) } }
        assertArrayEquals(data, open(out.toByteArray()))
    }

    @Test
    fun `a wrong password is told apart from a damaged file`() {
        val file = seal(Random(2).nextBytes(2 * CHUNK))
        assertThrows(WrongPasswordException::class.java) { open(file, "Correct horse") }
        file[file.size - 1] = (file.last() + 1).toByte()
        val e = assertThrows(IOException::class.java) { open(file) }
        assertFalse(e is WrongPasswordException)
    }

    @Test
    fun `a file cut off anywhere is refused`() {
        val file = seal(Random(3).nextBytes(3 * CHUNK))
        for (length in listOf(HEADER, HEADER + 5, HEADER + SEALED, HEADER + SEALED + 1, HEADER + 2 * SEALED, file.size - 1)) {
            assertThrows(IOException::class.java) { open(file.copyOf(length)) }
        }
        // Between two chunks, with the right password: it says so.
        val e = assertThrows(IOException::class.java) { open(file.copyOf(HEADER + SEALED)) }
        assertFalse(e is WrongPasswordException)
    }

    @Test
    fun `chunks can't be swapped, dropped or added`() {
        val file = seal(Random(4).nextBytes(4 * CHUNK))
        val header = file.copyOf(HEADER)
        val chunks = file.drop(HEADER).chunked(SEALED).map { it.toByteArray() }
        for (order in listOf(listOf(0, 2, 1, 3), listOf(0, 1, 3), listOf(0, 1, 2, 3, 3), listOf(0, 1, 2))) {
            assertThrows(IOException::class.java) { open(order.fold(header) { all, i -> all + chunks[i] }) }
        }
    }

    @Test
    fun `the header is checked too`() {
        val file = seal(byteArrayOf(1, 2, 3))
        file[HEADER - 1] = (file[HEADER - 1] + 1).toByte()
        assertThrows(IOException::class.java) { open(file) }
    }

    @Test
    fun `the same data never looks the same twice, and is recognised`() {
        val data = ByteArray(100)
        val file = seal(data)
        assertFalse(file.contentEquals(seal(data)))
        assertTrue(EncryptedBackup.isEncrypted(file.inputStream()))
        assertFalse(EncryptedBackup.isEncrypted("PK\u0003\u0004 a zip file".byteInputStream()))
        assertFalse(EncryptedBackup.isEncrypted("TESS".byteInputStream()))
    }

    private companion object {
        const val CHUNK = 64 * 1024
        const val SEALED = CHUNK + 16
        const val HEADER = 60
    }
}
