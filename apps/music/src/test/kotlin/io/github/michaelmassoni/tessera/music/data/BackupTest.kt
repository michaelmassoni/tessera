package io.github.michaelmassoni.tessera.music.data

import io.github.michaelmassoni.tessera.core.settings.BackupArchive
import io.github.michaelmassoni.tessera.core.settings.BackupManifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File

/** What Music's manifest leaves out of backups, and what a restore does with it. */
class BackupTest {
    @get:Rule val folder = TemporaryFolder()

    private val exclude =
        Regex("BACKUP_EXCLUDE\"\\s+android:value=\"([^\"]+)\"")
            .find(File("src/main/AndroidManifest.xml").readText())!!
            .groupValues[1]
            .split(',')

    private fun put(
        path: String,
        text: String,
    ) = File(folder.root, path).run {
        parentFile!!.mkdirs()
        writeText(text)
    }

    private fun backup(exclude: List<String>): ByteArray =
        ByteArrayOutputStream()
            .also { BackupArchive.write(it, BackupManifest("music", "Music", 1, 0), mapOf("files" to File(folder.root, "files")), exclude) }
            .toByteArray()

    private fun restore(backup: ByteArray) =
        BackupArchive.restore(backup.inputStream(), mapOf("files" to File(folder.root, "files")), File(folder.root, "staging"), exclude)

    @Test fun `downloads and the queue stay out, and a restore leaves them alone`() {
        put("files/playlists.json", "old")
        put("files/downloads/a/1.mp3", "old song")
        put("files/queue.json", "old queue")
        put("files/queue-position.json", "old position")
        val withoutDownloads = backup(exclude)
        // One made before downloads were left out.
        val withDownloads = backup(emptyList())
        for (backup in listOf(withoutDownloads, withDownloads)) {
            File(folder.root, "files/downloads/a/1.mp3").delete()
            put("files/playlists.json", "new")
            put("files/downloads/a/2.mp3", "new song")
            put("files/queue-position.json", "new position")
            restore(backup)
            assertEquals("old", File(folder.root, "files/playlists.json").readText())
            assertEquals("new song", File(folder.root, "files/downloads/a/2.mp3").readText())
            assertEquals("new position", File(folder.root, "files/queue-position.json").readText())
            assertFalse(File(folder.root, "files/downloads/a/1.mp3").exists())
        }
    }
}
