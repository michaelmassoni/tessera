package io.github.michaelmassoni.tessera.calendar.engine

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneOffset

class IcsTest {
    @Test(timeout = 5_000)
    fun `an event with a 2 MB attachment reads quickly, folded lines joined`() {
        val attachment = "x".repeat(2_000_000).chunked(74).joinToString("\r\n ")
        val text =
            "BEGIN:VCALENDAR\r\nBEGIN:VEVENT\r\nATTACH:$attachment\r\nSUMMARY:Lun\r\n ch\r\n" +
                "DTSTART:20270105T010000Z\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n"
        assertEquals("Lunch", Ics.parse(text, ZoneOffset.UTC).single().title)
    }
}
