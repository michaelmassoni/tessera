package io.github.michaelmassoni.tessera.core.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class AutoBackupRulesTest {
    private val hour = 3_600_000L
    private val day = 24 * hour
    private val now = 1_797_909_300_000

    @Test
    fun `due once the interval has nearly passed`() {
        assertTrue(AutoBackupRules.due(BackupInterval.Weekly, null, now))
        assertFalse(AutoBackupRules.due(BackupInterval.Weekly, now - 6 * day, now))
        assertTrue(AutoBackupRules.due(BackupInterval.Weekly, now - 7 * day + 2 * hour, now))
        assertFalse(AutoBackupRules.due(BackupInterval.Daily, now - 5 * hour, now))
        assertTrue(AutoBackupRules.due(BackupInterval.Monthly, now - 31 * day, now))
    }

    @Test
    fun `a clock set back doesn't put backups off`() {
        assertTrue(AutoBackupRules.due(BackupInterval.Monthly, now + 100 * day, now))
    }

    @Test
    fun `names say when, and whether it's encrypted`() {
        assertEquals("Tessera automatic 2026-12-22 0315.zip", AutoBackupRules.fileName(now, ZoneOffset.UTC, encrypted = false))
        assertEquals("Tessera automatic 2026-12-22 0315.tessera", AutoBackupRules.fileName(now, ZoneOffset.UTC, encrypted = true))
    }

    @Test
    fun `the newest five are kept`() {
        val made = (1..7).map { MadeBackup("file$it", complete = true) }
        assertEquals(made.take(2), AutoBackupRules.outdated(made))
        assertEquals(emptyList<MadeBackup>(), AutoBackupRules.outdated(made.take(5)))
    }

    @Test
    fun `one that missed an app never pushes out a complete one, and goes once there is a newer one`() {
        val complete = (1..5).map { MadeBackup("file$it", complete = true) }
        val missed = MadeBackup("missed", complete = false)
        assertEquals(emptyList<MadeBackup>(), AutoBackupRules.outdated(complete + missed))
        assertEquals(listOf(missed), AutoBackupRules.outdated(complete + missed + missed.copy(uri = "again")))
        val after = complete + missed + MadeBackup("file6", complete = true)
        assertEquals(listOf(complete.first(), missed), AutoBackupRules.outdated(after))
    }

    @Test
    fun `it tells once, and leaves a single hiccup alone`() {
        assertTrue(AutoBackupRules.shouldNotify(AutoBackupProblem.Folder, 1, alreadyTold = false))
        assertTrue(AutoBackupRules.shouldNotify(AutoBackupProblem.Password, 1, alreadyTold = false))
        assertFalse(AutoBackupRules.shouldNotify(AutoBackupProblem.Failed, 1, alreadyTold = false))
        assertTrue(AutoBackupRules.shouldNotify(AutoBackupProblem.Failed, 2, alreadyTold = false))
        assertFalse(AutoBackupRules.shouldNotify(AutoBackupProblem.Failed, 3, alreadyTold = true))
    }
}
