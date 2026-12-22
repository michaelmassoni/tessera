package io.github.michaelmassoni.tessera.recorder

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.michaelmassoni.tessera.core.settings.AppBackup
import io.github.michaelmassoni.tessera.recorder.data.SpeechModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream

@RunWith(AndroidJUnit4::class)
class BackupTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun `backups leave out the speech model, and a restore keeps an installed one`() {
        val model = SpeechModel(context).file
        model.parentFile?.mkdirs()
        model.writeText("model")
        val settings = File(context.filesDir, "other.txt").apply { writeText("then") }

        val backup = ByteArrayOutputStream().also(AppBackup(context)::write).toByteArray()
        val names = ZipInputStream(ByteArrayInputStream(backup)).use { zip -> generateSequence { zip.nextEntry?.name }.toList() }
        assertFalse(names.any { it.startsWith("files/models") })

        settings.writeText("now")
        AppBackup(context).restore(ByteArrayInputStream(backup))
        assertEquals("then", settings.readText())
        assertEquals("model", model.readText())
    }
}
