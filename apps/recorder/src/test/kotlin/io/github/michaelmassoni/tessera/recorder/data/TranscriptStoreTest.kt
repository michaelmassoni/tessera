package io.github.michaelmassoni.tessera.recorder.data

import io.github.michaelmassoni.tessera.recorder.engine.AudioKey
import io.github.michaelmassoni.tessera.recorder.engine.Segment
import io.github.michaelmassoni.tessera.recorder.engine.Transcript
import io.github.michaelmassoni.tessera.recorder.engine.Waveform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class TranscriptStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    /** A phone: its recordings (audio by id), Recorder's files, and what a backup of them holds. */
    private inner class Phone(
        name: String,
    ) {
        val files: File = tmp.newFolder("$name-files")
        val noBackup: File = tmp.newFolder("$name-no-backup")
        val audio = mutableMapOf<Long, String>()
        val modified = mutableMapOf<Long, Long>()
        var restoredAt: Long? = null
        var read = 0
        var mediaVersion = "1"

        fun file(id: Long) = AudioFile(id, audio.getValue(id).length.toLong(), modified[id] ?: 0)

        /** As the app opens it: nothing remembered but the files. */
        fun store() =
            TranscriptStore(files, noBackup, { mediaVersion }, { restoredAt }) { id ->
                read++
                audio[id]?.let(::keyOf)
            }

        fun shown(): Map<Long, String> = store().all(audio.keys.map(::file)).mapValues { it.value.text() }

        fun transcribe(
            id: Long,
            text: String,
        ) = store().save(file(id), keyOf(audio.getValue(id)), words(text))

        /** What Tessera backups carry: files/, without the waveforms (the manifest leaves them out). */
        fun restoreFrom(other: Phone) {
            files
                .listFiles()
                .orEmpty()
                .filter { it.name != "waveforms" }
                .forEach { it.deleteRecursively() }
            other.files
                .listFiles()
                .orEmpty()
                .filter { it.name != "waveforms" }
                .forEach { it.copyRecursively(File(files, it.name)) }
        }

        /** Files as 1.0.1 kept them, by id. */
        fun old(
            id: Long,
            text: String,
            wave: ByteArray,
        ) {
            File(files, "transcripts").mkdirs()
            File(files, "waves").mkdirs()
            File(files, "transcripts/$id.tsv").writeText(words(text).encode())
            File(files, "waves/$id.bin").writeBytes(Waveform(wave).encode())
        }
    }

    private fun keyOf(audio: String) = AudioKey.of(audio.byteInputStream())

    private fun words(text: String) = Transcript(listOf(Segment(0, 500, text)))

    private fun wave(seed: Int) = ByteArray(200) { ((it * seed) % 251).toByte() }

    @Test fun `the key is the size and the hash of the audio, and names the file`() {
        val key = keyOf("abc")
        assertEquals(AudioKey(3, "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"), key)
        assertEquals(key, AudioKey.parse(key.toString()))
        assertNull(AudioKey.parse("12"))
        assertNull(AudioKey.parse("3-nothex"))
    }

    @Test fun `a transcript follows its recording to another phone, whatever its id there`() {
        val old = Phone("old")
        old.audio[7] = "meeting"
        old.transcribe(7, "hello")
        val new = Phone("new")
        // Another recording has the old id, even of the same size.
        new.audio[7] = "lecture"
        new.audio[90] = "meeting"
        new.restoreFrom(old)
        assertEquals(mapOf(90L to "hello"), new.shown())
    }

    @Test fun `a transcript restored before its recording waits for it`() {
        val old = Phone("old")
        old.audio[7] = "meeting"
        old.transcribe(7, "hello")
        val new = Phone("new")
        new.restoreFrom(old)
        assertTrue(new.shown().isEmpty())
        new.audio[3] = "something else"
        assertTrue(new.shown().isEmpty())
        new.audio[4] = "meeting"
        assertEquals(mapOf(4L to "hello"), new.shown())
    }

    @Test fun `only a recording the size of a transcript's is read, and only once`() {
        val phone = Phone("p")
        phone.audio[1] = "meeting"
        phone.transcribe(1, "hello")
        phone.audio[2] = "a much longer recording"
        phone.audio[3] = "lecture"
        phone.shown()
        assertEquals("the one of the same size", 1, phone.read)
        assertEquals(mapOf(1L to "hello"), phone.shown())
        assertEquals(1, phone.read)
        // Renamed or touched: read again, and still found.
        phone.modified[1] = 5
        assertEquals(mapOf(1L to "hello"), phone.shown())
        assertEquals(2, phone.read)
    }

    @Test fun `audio that changed loses its transcript`() {
        val phone = Phone("p")
        phone.audio[1] = "meeting"
        phone.transcribe(1, "hello")
        phone.audio[1] = "MEETING"
        phone.modified[1] = 5
        assertTrue(phone.shown().isEmpty())
    }

    @Test fun `ids given out afresh aren't trusted`() {
        val phone = Phone("p")
        phone.audio[1] = "meeting"
        phone.transcribe(1, "hello")
        // Android's media database was reset: 1 is now another recording of the same size and date.
        phone.mediaVersion = "2"
        phone.audio[1] = "lecture"
        phone.audio[2] = "meeting"
        assertEquals(mapOf(2L to "hello"), phone.shown())
    }

    @Test fun `deleting a recording takes its transcript, unless a copy still has it`() {
        val phone = Phone("p")
        phone.audio[1] = "meeting"
        phone.audio[2] = "meeting"
        phone.transcribe(1, "hello")
        assertEquals(setOf(1L, 2L), phone.shown().keys)
        phone.store().delete(1)
        phone.audio.remove(1)
        assertEquals(mapOf(2L to "hello"), phone.shown())
        phone.store().delete(2)
        assertTrue(File(phone.files, "transcripts").list().isNullOrEmpty())
    }

    @Test fun `transcripts and waveforms from before the update carry on`() {
        val phone = Phone("p")
        phone.audio[1] = "meeting"
        phone.old(1, "hello", wave(3))
        phone.old(2, "in the trash", wave(5))
        assertEquals(mapOf(1L to "hello"), phone.shown())
        assertTrue(File(phone.files, "waveforms/1.bin").exists())
        assertFalse(File(phone.files, "transcripts/1.tsv").exists())
        // Back from the trash later.
        phone.audio[2] = "lecture"
        assertEquals(mapOf(1L to "hello", 2L to "in the trash"), phone.shown())
        assertFalse(File(phone.files, "transcripts/2.tsv").exists())
    }

    @Test fun `a backup from before the update is only believed for a recording with the same waveform`() {
        val backup = Phone("backup")
        backup.old(1, "hello", wave(3))
        backup.old(2, "bye", wave(5))
        backup.old(3, "quiet", ByteArray(200))

        val same = Phone("same")
        same.audio[1] = "meeting"
        same.audio[2] = "lecture"
        same.audio[3] = "silence"
        same.old(1, "hello", wave(3))
        same.old(2, "bye", wave(5))
        same.old(3, "quiet", ByteArray(200))
        same.shown()
        // 2 was trimmed since the backup was made.
        File(same.files, "waveforms/2.bin").writeBytes(Waveform(wave(7)).encode())
        same.restoreFrom(backup)
        assertEquals("silence looks like any other silence", mapOf(1L to "hello"), same.shown())
        assertTrue("kept", File(same.files, "transcripts/2.tsv").exists())

        val other = Phone("other")
        other.audio[1] = "someone else"
        other.shown()
        File(other.files, "waveforms").mkdirs()
        File(other.files, "waveforms/1.bin").writeBytes(Waveform(wave(11)).encode())
        other.restoreFrom(backup)
        assertTrue(other.shown().isEmpty())
        assertTrue("kept", File(other.files, "transcripts/1.tsv").exists())
    }

    @Test fun `an old backup restored before the app was ever opened isn't believed either`() {
        val backup = Phone("backup")
        backup.old(1, "hello", wave(3))
        val new = Phone("new")
        new.restoreFrom(backup)
        new.restoredAt = System.currentTimeMillis() + 1_000
        new.audio[1] = "someone else"
        assertTrue(new.shown().isEmpty())
        assertFalse(File(new.files, "waveforms/1.bin").exists())
        assertTrue("kept", File(new.files, "transcripts/1.tsv").exists())
    }

    @Test fun `a transcript made after an old restore is this phone's own`() {
        val phone = Phone("p")
        phone.audio[1] = "meeting"
        phone.old(1, "hello", wave(3))
        phone.restoredAt = 1_000
        assertEquals(mapOf(1L to "hello"), phone.shown())
    }

    @Test fun `a file that can't be read has no transcript, and is tried again`() {
        val old = Phone("old")
        old.audio[1] = "meeting"
        old.transcribe(1, "hello")
        val new = Phone("new")
        new.restoreFrom(old)
        val locked = TranscriptStore(new.files, new.noBackup, { "1" }, { null }) { null }
        assertTrue(locked.all(listOf(AudioFile(1, 7, 0))).isEmpty())
        new.audio[1] = "meeting"
        assertEquals(mapOf(1L to "hello"), new.shown())
    }
}
