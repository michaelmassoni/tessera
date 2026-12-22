package io.github.michaelmassoni.tessera.notes.sync

import io.github.michaelmassoni.tessera.notes.engine.Note
import org.junit.Assert.assertEquals
import org.junit.Test

class NoteSyncTest {
    private val note = Note("a", "Title", "text")
    private val edited = note.copy(body = "edited")
    private val known = SyncedNote("Title.md", "1", "", note)

    private fun plan(
        here: Note?,
        there: String?,
        known: SyncedNote? = this.known,
        complete: Boolean = true,
    ) = NoteSync.plan(
        listOfNotNull(here).associateBy {
            it.id
        },
        listOfNotNull(known),
        listOfNotNull(there).associateBy { "Title.md" },
        complete,
    )

    @Test
    fun `nothing changed, nothing to do`() = assertEquals(emptyList<SyncStep>(), plan(note, "1"))

    @Test
    fun `a change goes to the other side`() {
        assertEquals(listOf(SyncStep.Upload(edited, known)), plan(edited, "1"))
        assertEquals(listOf(SyncStep.Download("Title.md", "2", known)), plan(note, "2"))
    }

    @Test
    fun `changed on both sides, both are kept`() =
        assertEquals(listOf(SyncStep.Download("Title.md", "2", known, keep = edited)), plan(edited, "2"))

    @Test
    fun `a deletion goes to the other side, unless that one was changed`() {
        assertEquals(listOf(SyncStep.DeleteFile(known)), plan(null, "1"))
        assertEquals(listOf(SyncStep.TrashNote(known)), plan(note, null))
        assertEquals(listOf(SyncStep.Download("Title.md", "2", known)), plan(null, "2"))
        assertEquals(listOf(SyncStep.Upload(edited, null)), plan(edited, null))
        assertEquals(listOf(SyncStep.Forget(known)), plan(null, null))
    }

    @Test
    fun `no file is deleted when a note couldn't be read`() = assertEquals(emptyList<SyncStep>(), plan(null, "1", complete = false))

    @Test
    fun `new ones go both ways, but not from Trash`() {
        assertEquals(listOf(SyncStep.Upload(note, null)), plan(note, null, known = null))
        assertEquals(listOf(SyncStep.Download("Title.md", "1", null)), plan(null, "1", known = null))
        assertEquals(emptyList<SyncStep>(), plan(note.copy(trashedAt = 1), null, known = null))
    }
}
