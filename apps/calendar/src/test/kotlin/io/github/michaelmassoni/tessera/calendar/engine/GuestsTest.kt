package io.github.michaelmassoni.tessera.calendar.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuestsTest {
    private val organizer = AttendeeRow("Ana@example.org", organizer = true)

    @Test
    fun `an organiser who also takes part is one guest, first in the list`() {
        val guests =
            Guests.of(
                listOf(AttendeeRow("li@example.org", type = 2, status = 4), organizer, AttendeeRow("ana@example.org", "Ana", status = 1)),
                setOf("li@example.org"),
            )
        assertEquals(listOf("ana@example.org", "li@example.org"), guests.list.map { it.email })
        assertEquals(Guest("ana@example.org", "Ana", organizer = true, answer = Answer.Yes), guests.list.first())
        assertEquals(Guest("li@example.org", optional = true, answer = Answer.Maybe), guests.me)
        assertTrue(guests.canAnswer)
    }

    @Test
    fun `the organiser and people who aren't invited have nothing to answer`() {
        val rows = listOf(organizer, AttendeeRow("li@example.org", status = 3))
        assertFalse(Guests.of(rows, setOf("ana@example.org")).canAnswer)
        assertFalse(Guests.of(rows, setOf("sam@example.org")).canAnswer)
        assertNull(Guests.of(rows, emptySet()).me)
        assertNull(
            Guests
                .of(rows, emptySet())
                .list
                .last()
                .answer,
        )
    }

    @Test
    fun `rooms aren't guests, and an organiser alone isn't a guest list`() {
        assertEquals(Guests(), Guests.of(listOf(organizer, AttendeeRow("room@example.org", type = 3)), emptySet()))
    }
}
