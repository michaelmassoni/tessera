package io.github.michaelmassoni.tessera.core.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class AutoBackupStateTest {
    @Test
    fun `everything comes back`() {
        val state =
            AutoBackupState(
                on = true,
                folder = "content://a/tree/primary%3ABackups",
                folderName = "Backups = très: #1",
                interval = BackupInterval.Monthly,
                sealedKey = "abc+/==",
                salt = "c2FsdA==",
                iterations = 600_000,
                lastGood = 5,
                problem = AutoBackupProblem.Failed,
                missed = listOf("Notes", "Clock"),
                leftOut = listOf("Authenticator"),
                failures = 2,
                told = true,
                made = listOf(MadeBackup("content://a/1", complete = true), MadeBackup("content://a/2", complete = false)),
                running = true,
                writing = "content://a/3",
            )
        assertEquals(state, AutoBackupState.decode(state.encode()))
        assertEquals(AutoBackupState(), AutoBackupState.decode(AutoBackupState().encode()))
    }
}
