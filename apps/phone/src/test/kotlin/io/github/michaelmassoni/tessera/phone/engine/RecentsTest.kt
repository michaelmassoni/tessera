package io.github.michaelmassoni.tessera.phone.engine

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class RecentsTest {
    private fun at(
        month: Int,
        day: Int,
        hour: Int = 12,
        year: Int = 2026,
    ) = LocalDateTime.of(year, month, day, hour, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    private fun call(
        id: Long,
        number: String,
        type: CallType,
        date: Long,
        unread: Boolean = false,
    ) = CallEntry(id, number, null, type, date, 0, unread = unread)

    @Test
    fun `unread missed calls since Home was seen are new, the rest older`() {
        val seen = at(12, 18)
        val calls =
            listOf(
                call(1, "0412", CallType.Missed, at(12, 19, 9), unread = true),
                call(2, "0499", CallType.Outgoing, at(12, 19, 8)),
                call(3, "0412", CallType.Missed, at(12, 19, 7), unread = true),
                // Read by another dialler, or before Home was last seen.
                call(4, "0455", CallType.Missed, at(12, 19, 6)),
                call(5, "0466", CallType.Missed, at(12, 17), unread = true),
            )
        val sections = RecentSections.of(calls, seen)
        assertEquals(listOf(RecentSection.New, RecentSection.Older), sections.map { it.first })
        // The two new calls from 0412 collapse even with an older call between them.
        assertEquals(listOf(listOf(1L, 3L)), sections[0].second.map { it.ids })
        assertEquals(listOf(2L, 4L, 5L), sections[1].second.map { it.latest.id })
    }

    @Test
    fun `with nothing new there is only Older`() {
        val sections = RecentSections.of(listOf(call(1, "0412", CallType.Incoming, at(12, 19), unread = true)), 0)
        assertEquals(listOf(RecentSection.Older), sections.map { it.first })
        assertEquals(emptyList<RecentSection>(), RecentSections.of(emptyList(), 0).map { it.first })
    }

    @Test
    fun `time today, weekday this past week, then the date`() {
        val now = at(12, 19, 15)
        val zone = ZoneOffset.UTC
        assertEquals(RecentTimeStyle.Time, RecentTime.style(at(12, 19, 1), now, zone))
        assertEquals(RecentTimeStyle.Weekday, RecentTime.style(at(12, 18), now, zone))
        assertEquals(RecentTimeStyle.Weekday, RecentTime.style(at(12, 13), now, zone))
        assertEquals(RecentTimeStyle.Date, RecentTime.style(at(12, 12), now, zone))
        assertEquals(RecentTimeStyle.DateWithYear, RecentTime.style(at(12, 30, year = 2025), now, zone))
        // A date ahead of the clock isn't "today" or a weekday.
        assertEquals(RecentTimeStyle.Date, RecentTime.style(at(12, 20), now, zone))
    }

    @Test
    fun `calls without a name take the contact's, however the number is written`() {
        val saved = mapOf(numberKey("+61 455 123 456") to SavedNumber("Ada", 2, null))
        val calls =
            listOf(
                call(1, "0455123456", CallType.Incoming, at(12, 19, 9)),
                call(2, "+61455123456", CallType.Outgoing, at(12, 19, 8)),
                call(3, "0499000111", CallType.Incoming, at(12, 19, 7)),
                CallEntry(4, "0455123456", "Ada L", CallType.Incoming, at(12, 19, 6), 0),
            )
        val filled = CallerNames.fill(calls, saved)
        assertEquals(listOf("Ada", "Ada", null, "Ada L"), filled.map { it.name })
        assertEquals(2, filled[0].numberType)
        // The same number written two ways is one row.
        assertEquals(listOf(listOf(1L, 2L), listOf(3L)), CallLogGrouping.groups(filled.take(3)).map { it.ids })
    }
}
