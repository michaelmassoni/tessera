package io.github.michaelmassoni.tessera.core.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupChoiceTest {
    private val notes = BackupCandidate("notes", "Notes", own = true)
    private val tasks = BackupCandidate("tasks", "Tasks")
    private val clock = BackupCandidate("clock", "Clock")
    private val music = BackupCandidate("music", "Music", problem = BackupCandidate.Problem.TooOld)

    @Test fun `everything that can be backed up is on, this app first`() {
        val choice = BackupChoice.of(listOf(tasks, music, clock, notes))
        assertEquals(listOf(notes, clock, music, tasks), choice.apps)
        assertEquals(listOf(notes, clock, tasks), choice.chosen)
        assertEquals(listOf(music), choice.unavailable)
        assertFalse(choice.isOn(music))
    }

    @Test fun `an app turned off is left out, down to none`() {
        val apps = listOf(notes, tasks, music)
        val choice = BackupChoice.of(apps, off = setOf("tasks"))
        assertEquals(listOf(notes), choice.chosen)
        assertFalse(choice.isOn(tasks))
        assertTrue(BackupChoice.of(apps, off = setOf("tasks", "notes")).chosen.isEmpty())
    }

    @Test fun `each app's outcome is reported, a problem app's too`() {
        val results = AppResult.of(listOf(notes, tasks, clock, music), off = setOf("clock"), written = listOf("notes"))
        assertEquals(
            listOf(AppResult.Outcome.BackedUp, AppResult.Outcome.Failed, AppResult.Outcome.LeftOut, AppResult.Outcome.Failed),
            results.map { it.outcome },
        )
        assertEquals(listOf("Notes", "Tasks", "Clock", "Music"), results.map { it.label })
    }

    @Test fun `only Authenticator's row warns about its keys`() {
        assertTrue(BackupCandidate("io.github.michaelmassoni.tessera.authenticator", "Authenticator").unencrypted)
        assertTrue(BackupCandidate("io.github.michaelmassoni.tessera.journal", "Journal").unencrypted)
        assertFalse(notes.unencrypted)
    }
}
