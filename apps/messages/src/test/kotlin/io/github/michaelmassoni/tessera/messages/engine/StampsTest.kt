package io.github.michaelmassoni.tessera.messages.engine

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class StampsTest {
    private fun at(
        y: Int,
        mo: Int,
        d: Int,
        h: Int,
        m: Int = 0,
    ) = LocalDateTime.of(y, mo, d, h, m).toInstant(ZoneOffset.UTC).toEpochMilli()

    // Saturday 19 December 2026, 13:07.
    private val now = at(2026, 12, 19, 13, 7)

    private fun ago(at: Long) = Stamps.ago(at, now, ZoneOffset.UTC)

    @Test fun `recent messages count minutes`() {
        assertEquals(Ago.Now, ago(now - 30_000))
        assertEquals(Ago.Now, ago(now + 60_000))
        assertEquals(Ago.Minutes(1), ago(now - 60_000))
        assertEquals(Ago.Minutes(36), ago(at(2026, 12, 19, 12, 31)))
    }

    @Test fun `older messages go by the calendar day`() {
        assertEquals(Ago.Today, ago(at(2026, 12, 19, 0, 5)))
        assertEquals(Ago.Yesterday, ago(at(2026, 12, 18, 23, 59)))
        assertEquals(Ago.ThisWeek, ago(at(2026, 12, 13, 9)))
        assertEquals(Ago.ThisYear, ago(at(2026, 12, 12, 9)))
        assertEquals(Ago.Older, ago(at(2025, 12, 30, 9)))
    }

    @Test fun `just after midnight, an hour ago is yesterday`() {
        val early = at(2026, 12, 19, 0, 30)
        assertEquals(Ago.Minutes(50), Stamps.ago(at(2026, 12, 18, 23, 40), early, ZoneOffset.UTC))
        assertEquals(Ago.Yesterday, Stamps.ago(at(2026, 12, 18, 23, 0), early, ZoneOffset.UTC))
    }
}
