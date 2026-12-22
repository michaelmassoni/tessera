package io.github.michaelmassoni.tessera.core.settings

import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

/** Backups that were cut off, and apps that fail or take their time. */
@RunWith(AndroidJUnit4::class)
class BackupSafetyTest {
    @get:Rule val tmp = TemporaryFolder()

    private val manifest = BackupManifest("io.example.notes", "Notes", 5, 1_000)
    private val suite = BackupManifest(BackupArchive.SUITE, "Tessera", 0, 1)

    private fun backup(): ByteArray {
        val files = tmp.newFolder()
        repeat(3) { File(files, "$it.json").writeText("note $it ".repeat(50)) }
        return ByteArrayOutputStream().also { BackupArchive.write(it, manifest, mapOf("files" to files)) }.toByteArray()
    }

    @Test fun `a backup cut off anywhere is refused with the data untouched`() {
        val whole = backup()
        val data = tmp.newFolder().also { File(it, "mine.json").writeText("mine") }
        val staging = File(tmp.root, "staging")
        for (length in 0 until whole.size) {
            val cut = whole.copyOf(length)
            val result = runCatching { BackupArchive.restore(ByteArrayInputStream(cut), mapOf("files" to data), staging) }
            assertTrue("cut at $length of ${whole.size}", result.isFailure)
            assertEquals("cut at $length", listOf("mine.json"), data.list()?.toList())
        }
        assertFalse(staging.exists())
        BackupArchive.restore(ByteArrayInputStream(whole), mapOf("files" to data), staging)
        assertEquals(listOf("0.json", "1.json", "2.json"), data.list()?.sorted())
    }

    @Test fun `a cut-off backup says so`() {
        val whole = backup()
        val error =
            runCatching {
                BackupArchive.restore(ByteArrayInputStream(whole.copyOf(whole.size - 1)), emptyMap(), File(tmp.root, "staging"))
            }.exceptionOrNull()
        assertEquals(RestoreRefused.Reason.Incomplete, (error as? RestoreRefused)?.reason)
    }

    @Test fun `a cut-off suite backup is noticed, a whole one isn't refused`() {
        val whole =
            ByteArrayOutputStream()
                .also { out ->
                    BackupArchive.writeSuite(out, suite, File(tmp.root, "temp"), listOf("a" to { it.write(backup()) }))
                }.toByteArray()
        assertEquals(suite, BackupArchive.readSuite(ByteArrayInputStream(whole)) { _, _ -> })
        for (length in 0 until whole.size) {
            assertTrue(runCatching { BackupArchive.readSuite(ByteArrayInputStream(whole.copyOf(length))) { _, _ -> } }.isFailure)
        }
    }

    @Test fun `an app that fails or arrives cut off is left out, and the temporary file goes`() {
        val good = backup()
        val temp = File(tmp.root, "temp")
        val out = ByteArrayOutputStream()
        val written =
            BackupArchive.writeSuite(
                out,
                suite,
                temp,
                listOf(
                    "fails" to { o ->
                        o.write(good, 0, good.size / 2)
                        throw IOException("read error")
                    },
                    // What an older version's provider does when its backup fails.
                    "cut" to { o -> o.write(good, 0, good.size / 2) },
                    "empty" to { _ -> },
                    "good" to { o -> o.write(good) },
                ),
            )
        assertEquals(listOf("good"), written)
        assertFalse(temp.exists())
        val seen = mutableMapOf<String, ByteArray>()
        BackupArchive.readSuite(ByteArrayInputStream(out.toByteArray())) { pkg, input -> seen[pkg] = input.readBytes() }
        assertEquals(setOf("good"), seen.keys)
        assertArrayEquals(good, seen["good"])
    }

    @Test fun `a suite file that can't be written is an error, not a missing app`() {
        val full =
            object : java.io.OutputStream() {
                override fun write(b: Int): Unit = throw IOException("disk full")
            }
        val result = runCatching { BackupArchive.writeSuite(full, suite, File(tmp.root, "temp"), listOf("a" to { it.write(backup()) })) }
        assertTrue(result.isFailure)
    }

    /** Records how it was closed (Robolectric's pipes don't carry the error to the other end). */
    private class RecordingPipe(
        inner: ParcelFileDescriptor,
    ) : ParcelFileDescriptor(inner) {
        val closed = mutableListOf<String?>()

        override fun close() {
            closed += null
        }

        override fun closeWithError(msg: String?) {
            closed += msg
        }
    }

    private fun pipe() = RecordingPipe(ParcelFileDescriptor.open(tmp.newFile(), ParcelFileDescriptor.MODE_READ_WRITE))

    @Test fun `a pipe is closed with an error only when writing fails`() {
        val fine = pipe()
        fine.send { it.write(1) }
        assertEquals(listOf<String?>(null), fine.closed)
        val broken = pipe()
        assertTrue(runCatching { broken.send { throw IOException("read error") } }.isFailure)
        assertEquals(listOf<String?>("read error"), broken.closed)
    }

    @Test fun `a restore is waited for while it runs, and not when the peer has gone`() {
        var waited = 0L
        var asked = 0
        // A minute of restoring, then done.
        assertTrue(
            awaitRestore({ if (asked++ < 240) SharedSettingsProvider.STATUS_RUNNING else SharedSettingsProvider.STATUS_DONE }) {
                waited += it
            },
        )
        assertEquals(60_000L, waited)
        assertFalse(awaitRestore({ SharedSettingsProvider.STATUS_FAILED }) {})
        waited = 0
        assertFalse(awaitRestore({ null }) { waited += it })
        assertEquals(10_000L, waited)
        waited = 0
        assertFalse(awaitRestore({ SharedSettingsProvider.STATUS_RUNNING }) { waited += it })
        assertEquals(15 * 60_000L, waited)
    }
}
