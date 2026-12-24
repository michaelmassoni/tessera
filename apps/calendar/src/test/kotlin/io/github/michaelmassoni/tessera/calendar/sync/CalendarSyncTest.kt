package io.github.michaelmassoni.tessera.calendar.sync

import android.accounts.Account
import android.content.ContentUris
import android.content.ContentValues
import android.provider.CalendarContract
import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Reminders
import io.github.michaelmassoni.tessera.core.dav.DavKind
import io.github.michaelmassoni.tessera.core.dav.SyncException
import io.github.michaelmassoni.tessera.core.dav.SyncProblem
import io.github.michaelmassoni.tessera.core.dav.testing.FakeDav
import io.github.michaelmassoni.tessera.core.dav.testing.FakeProvider
import io.github.michaelmassoni.tessera.core.dav.testing.FakeTable
import io.github.michaelmassoni.tessera.core.dav.testing.RealServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Calendar sync against a pretend server and calendar database. */
@RunWith(RobolectricTestRunner::class)
class CalendarSyncTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val account = Account("tester@localhost", CalendarAccounts.ACCOUNT_TYPE)
    private val server = FakeDav(DavKind.CalDav)
    private lateinit var provider: FakeProvider
    private var calendar = 0L

    @Before
    fun setUp() {
        provider = FakeProvider.register(context, CalendarContract.AUTHORITY, FakeProvider(TABLES))
        calendar = addCalendar(server.collection)
    }

    @After
    fun tearDown() = server.close()

    private fun addCalendar(href: String) =
        ContentUris.parseId(
            provider.insert(
                Calendars.CONTENT_URI,
                ContentValues().apply {
                    put(Calendars.NAME, href)
                    put(Calendars.ACCOUNT_NAME, account.name)
                    put(Calendars.ACCOUNT_TYPE, account.type)
                },
            ),
        )

    private fun sync() = CalendarSync(context, account, server.client()).syncAll()

    private fun assertRefused() = assertEquals(SyncProblem.Other, assertThrows(SyncException::class.java) { sync() }.problem)

    private fun ics(
        uid: String,
        title: String,
        extra: String = "",
        more: String = "",
    ) = "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nBEGIN:VEVENT\r\nUID:$uid\r\nSUMMARY:$title\r\nDTSTART:20400102T030000Z\r\n" +
        "DTEND:20400102T040000Z\r\n${extra}END:VEVENT\r\n${more}END:VCALENDAR\r\n"

    private fun rows(where: String? = null) = provider.rows("events", where)

    private fun titles() = rows("${Events.DELETED} = 0").map { it[Events.TITLE] }.toSet()

    private fun event(title: String) = rows("${Events.TITLE} = '$title'").single()

    /** An edit in any calendar app: the provider marks the event for the sync. */
    private fun edit(
        title: String,
        newTitle: String,
    ) = provider.db.execSQL("UPDATE events SET title = '$newTitle', dirty = 1 WHERE title = '$title'")

    private fun add(title: String) =
        provider.insert(
            Events.CONTENT_URI,
            ContentValues().apply {
                put(Events.CALENDAR_ID, calendar)
                put(Events.TITLE, title)
                put(Events.DTSTART, 2_209_086_000_000)
                put(Events.DTEND, 2_209_089_600_000)
                put(Events.EVENT_TIMEZONE, "UTC")
                put(Events.DIRTY, 1)
            },
        )

    /** A deletion in any calendar app, as CalendarProvider2.deleteEventInternal does it. */
    private fun delete(title: String) {
        val e = event(title)
        if (e[Events._SYNC_ID].isNullOrEmpty()) {
            provider.db.execSQL("DELETE FROM events WHERE _id = ${e["_id"]}")
        } else {
            provider.db.execSQL("UPDATE events SET deleted = 1, dirty = 1 WHERE _id = ${e["_id"]}")
        }
    }

    private fun token() = provider.rows("calendars").first()[Calendars.CAL_SYNC1]

    @Test
    fun `events come down, and changes go up`() {
        server.store("a.ics", ics("a", "Lunch"))
        sync()
        assertEquals(setOf("Lunch"), titles())
        assertEquals(server.token, token())
        edit("Lunch", "Long lunch")
        add("Dinner")
        sync()
        assertTrue(
            server.resources
                .getValue("a.ics")
                .text
                .contains("SUMMARY:Long lunch"),
        )
        assertTrue(server.resources.values.any { it.text.contains("SUMMARY:Dinner") })
        assertTrue(rows("dirty = 1").isEmpty())
        sync()
        assertEquals(2, server.requests("PUT").size)
    }

    @Test
    fun `events go both ways with a real server`() =
        RealServer.each { real ->
            real.withCalendar("VEVENT") { collection ->
                val client = real.client

                fun sync() = CalendarSync(context, account, client).syncAll()

                fun texts() = client.fetch(collection, client.etags(collection, component = "VEVENT").map { it.href }).map { it.data!! }
                provider.db.execSQL("DELETE FROM events")
                provider.db.execSQL("DELETE FROM calendars")
                calendar = addCalendar(collection)
                val lunch =
                    ics(
                        "a",
                        "Lunch",
                        extra = "DTSTAMP:20260101T000000Z\r\nX-OTHER:kept\r\n",
                    ).replace("VERSION:2.0", "VERSION:2.0\r\nPRODID:-//Test//EN")
                assertEquals(201, client.put("${collection}a.ics", lunch, null).code)
                sync()
                assertEquals(setOf("Lunch"), titles())

                edit("Lunch", "Long lunch")
                add("Dinner")
                sync()
                assertEquals(2, texts().size)
                assertTrue(texts().any { "SUMMARY:Long lunch" in it && "X-OTHER:kept" in it })
                assertTrue(texts().any { "SUMMARY:Dinner" in it })
                assertTrue(rows("dirty = 1").isEmpty())
                val before = client.etags(collection, component = "VEVENT").map { it.etag }.toSet()
                sync()
                assertEquals("nothing changed", before, client.etags(collection, component = "VEVENT").map { it.etag }.toSet())

                delete("Dinner")
                client.delete("${collection}a.ics", null)
                sync()
                assertTrue(texts().isEmpty())
                assertTrue(rows().isEmpty())
            }
        }

    @Test
    fun `a deletion the server can't do now is tried again`() {
        server.store("a.ics", ics("a", "Lunch"))
        sync()
        delete("Lunch")
        server.refuse = { method, _ -> 503.takeIf { method == "DELETE" } }
        assertRefused()
        assertEquals("1", event("Lunch")[Events.DELETED])
        server.refuse = { _, _ -> null }
        sync()
        assertTrue(server.resources.isEmpty())
        assertTrue(rows().isEmpty())
    }

    @Test
    fun `a deletion the server forbids brings the event back`() {
        server.store("a.ics", ics("a", "Lunch"))
        sync()
        delete("Lunch")
        server.refuse = { method, _ -> 403.takeIf { method == "DELETE" } }
        assertRefused()
        assertEquals(setOf("Lunch"), titles())
        assertEquals("0", event("Lunch")[Events.DIRTY])
        sync()
    }

    @Test
    fun `an event already gone from the server is deleted here`() {
        server.store("a.ics", ics("a", "Lunch"))
        sync()
        delete("Lunch")
        server.remove("a.ics")
        sync()
        assertTrue(rows().isEmpty())
    }

    @Test
    fun `one refused event doesn't hold up the others, and stays to be sent`() {
        for (status in listOf(400, 403, 413, 500)) {
            server.store("a$status.ics", ics("a$status", "Bad"))
            server.store("b$status.ics", ics("b$status", "Good"))
            sync()
            edit("Bad", "Bad edited")
            edit("Good", "Good edited")
            server.store("c$status.ics", ics("c$status", "New"))
            server.refuse = { method, name -> status.takeIf { method == "PUT" && name.startsWith("a") } }
            assertRefused()
            assertEquals("$status", setOf("Bad edited", "Good edited", "New"), titles())
            assertEquals("1", event("Bad edited")[Events.DIRTY])
            assertTrue(
                server.resources
                    .getValue("b$status.ics")
                    .text
                    .contains("Good edited"),
            )
            // Sent once the server takes it.
            server.refuse = { _, _ -> null }
            sync()
            assertTrue(
                server.resources
                    .getValue("a$status.ics")
                    .text
                    .contains("Bad edited"),
            )
            server.resources.keys
                .toList()
                .forEach(server::remove)
            sync()
            assertTrue(rows().isEmpty())
        }
    }

    @Test
    fun `a refused edit isn't lost when the server's copy or token changes meanwhile`() {
        server.store("a.ics", ics("a", "Lunch"))
        sync()
        edit("Lunch", "Mine")
        server.refuse = { method, _ -> 500.takeIf { method == "PUT" } }
        server.store("a.ics", ics("a", "Theirs"))
        assertRefused()
        assertEquals(setOf("Mine"), titles())
        // Both changed it: the server's version wins, as docs/sync.md says.
        server.refuse = { _, _ -> null }
        sync()
        assertEquals(setOf("Theirs"), titles())
        assertEquals("0", event("Theirs")[Events.DIRTY])
    }

    @Test
    fun `another calendar still syncs when one fails`() {
        val broken = FakeDav(DavKind.CalDav)
        broken.refuse = { _, _ -> 500 }
        provider.db.execSQL("UPDATE calendars SET name = '${broken.collection}'")
        addCalendar(server.collection)
        server.store("a.ics", ics("a", "Lunch"))
        assertRefused()
        assertEquals(setOf("Lunch"), titles())
        broken.close()
    }

    @Test
    fun `a refused password or a lost connection stops at once`() {
        add("One")
        add("Two")
        server.refuse = { _, _ -> 401 }
        assertEquals(SyncProblem.WrongLogin, assertThrows(SyncException::class.java) { sync() }.problem)
        assertEquals(1, server.requests.size)
        val client = server.client()
        server.close()
        assertEquals(
            SyncProblem.Unreachable,
            assertThrows(SyncException::class.java) { CalendarSync(context, account, client).syncAll() }.problem,
        )
        assertEquals(2, rows("dirty = 1").size)
    }

    @Test
    fun `an event the server sent no data for comes with the next sync`() {
        server.store("a.ics", ics("a", "Lunch"))
        server.store("b.ics", ics("b", "Dinner"))
        server.withoutData += "a.ics"
        sync()
        assertEquals(setOf("Dinner"), titles())
        server.withoutData.clear()
        sync()
        assertEquals(setOf("Dinner", "Lunch"), titles())
        assertEquals(server.token, token())
    }

    @Test
    fun `an expired token compares everything, deletions included`() {
        server.store("a.ics", ics("a", "Lunch"))
        server.store("b.ics", ics("b", "Dinner"))
        server.store("c.ics", ics("c", "Tea"))
        sync()
        server.remove("a.ics")
        server.oldestToken = 4
        sync()
        assertEquals(setOf("Dinner", "Tea"), titles())
        // Deleted before the first listing with a new token, which can't name it.
        server.remove("b.ics")
        sync()
        assertEquals(setOf("Tea"), titles())
        assertEquals(server.token, token())
    }

    @Test
    fun `a listing in parts is read to its end`() {
        repeat(5) { server.store("$it.ics", ics("$it", "Event $it")) }
        server.pageSize = 2
        sync()
        assertEquals(5, titles().size)
        assertEquals(server.token, token())
    }

    private val standup =
        ics(
            "s",
            "Standup",
            extra = "RRULE:FREQ=DAILY;COUNT=5\r\n",
            more =
                "BEGIN:VEVENT\r\nUID:s\r\nSUMMARY:Late standup\r\nRECURRENCE-ID:20400104T030000Z\r\n" +
                    "DTSTART:20400104T050000Z\r\nDTEND:20400104T060000Z\r\nEND:VEVENT\r\n",
        )

    @Test
    fun `deleting a changed occurrence leaves it out of the series here and on the server`() {
        server.store("s.ics", standup)
        sync()
        delete("Late standup")
        sync()
        val text = server.resources.getValue("s.ics").text
        assertTrue(text, text.contains("EXDATE:20400104T030000Z"))
        assertFalse(text, text.contains("RECURRENCE-ID"))
        val series = rows().single()
        assertEquals("20400104T030000Z", series[Events.EXDATE])
        assertEquals("FREQ=DAILY;COUNT=5", series[Events.RRULE])
        // And the next edit of the series keeps it out.
        edit("Standup", "Morning standup")
        sync()
        assertTrue(
            server.resources
                .getValue("s.ics")
                .text
                .contains("EXDATE:20400104T030000Z"),
        )
    }

    @Test
    fun `changed occurrences synced before they had a sync id get one`() {
        server.store("s.ics", standup)
        sync()
        provider.db.execSQL("UPDATE events SET _sync_id = NULL WHERE original_id IS NOT NULL")
        sync()
        delete("Late standup")
        assertEquals("1", event("Late standup")[Events.DELETED])
    }

    @Test
    fun `a refused change to an occurrence stays`() {
        server.store("s.ics", standup)
        sync()
        edit("Late standup", "Later standup")
        server.refuse = { method, _ -> 500.takeIf { method == "PUT" } }
        server.store("s.ics", standup.replace("Late standup", "Theirs"))
        assertRefused()
        assertEquals(setOf("Standup", "Later standup"), titles())
        assertNull(rows("title = 'Theirs'").firstOrNull())
    }

    private val invitation =
        "ORGANIZER:mailto:ana@example.org\r\nATTENDEE;CN=Sam;RSVP=TRUE;PARTSTAT=NEEDS-ACTION:mailto:sam@example.org\r\n" +
            "ATTENDEE;PARTSTAT=NEEDS-ACTION;X-KEPT=1:mailto:li@example.org\r\n"

    /** An answer in any calendar app: the provider marks the event for the sync. */
    private fun answer(status: Int) {
        provider.db.execSQL("UPDATE attendees SET attendeeStatus = $status WHERE attendeeEmail = 'sam@example.org'")
        provider.db.execSQL("UPDATE events SET dirty = 1")
    }

    private fun onServer() =
        server.resources
            .getValue("a.ics")
            .text
            .replace("\r\n ", "")

    @Test
    fun `an answer goes up, and nothing else about the guests changes`() {
        server.store("a.ics", ics("a", "Lunch", extra = invitation))
        sync()
        answer(1)
        sync()
        assertTrue(onServer().contains("ATTENDEE;CN=Sam;PARTSTAT=ACCEPTED:mailto:sam@example.org"))
        assertTrue(onServer().contains("ATTENDEE;PARTSTAT=NEEDS-ACTION;X-KEPT=1:mailto:li@example.org"))
        assertTrue(rows("dirty = 1").isEmpty())
    }

    @Test
    fun `an answer survives someone else answering first`() {
        server.store("a.ics", ics("a", "Lunch", extra = invitation))
        sync()
        answer(2)
        server.store("a.ics", ics("a", "Lunch at one", extra = invitation.replace("NEEDS-ACTION;X", "ACCEPTED;X")))
        sync()
        assertTrue(onServer().contains("ATTENDEE;CN=Sam;PARTSTAT=DECLINED:mailto:sam@example.org"))
        assertTrue(onServer().contains("ATTENDEE;PARTSTAT=ACCEPTED;X-KEPT=1:mailto:li@example.org"))
        assertEquals(setOf("Lunch at one"), titles())
        assertEquals("2", provider.rows("attendees", "attendeeEmail = 'sam@example.org'").single()[Attendees.ATTENDEE_STATUS])
    }

    @Test
    fun `an edit still gives way to the server, answer or not`() {
        server.store("a.ics", ics("a", "Lunch", extra = invitation))
        sync()
        answer(1)
        edit("Lunch", "My lunch")
        server.store("a.ics", ics("a", "Lunch at one", extra = invitation))
        sync()
        assertEquals(setOf("Lunch at one"), titles())
        assertTrue(onServer().contains("CN=Sam;RSVP=TRUE;PARTSTAT=NEEDS-ACTION"))
    }

    private companion object {
        val TABLES =
            listOf(
                FakeTable(
                    "calendars",
                    listOf(Calendars.CALENDAR_COLOR, Calendars.CALENDAR_ACCESS_LEVEL),
                    listOf(
                        Calendars.NAME,
                        Calendars.ACCOUNT_NAME,
                        Calendars.ACCOUNT_TYPE,
                        Calendars.CALENDAR_DISPLAY_NAME,
                        Calendars.CAL_SYNC1,
                        Calendars.CAL_SYNC2,
                        Calendars.CAL_SYNC3,
                        Calendars.CAL_SYNC4,
                        Calendars.CAL_SYNC5,
                    ),
                ),
                FakeTable(
                    "events",
                    listOf(
                        Events.CALENDAR_ID,
                        Events.ORIGINAL_ID,
                        "${Events.DELETED} INTEGER DEFAULT 0, ${Events.DIRTY}",
                        Events.DTSTART,
                        Events.DTEND,
                        Events.ALL_DAY,
                        Events.STATUS,
                        Events.AVAILABILITY,
                        Events.ACCESS_LEVEL,
                        Events.ORIGINAL_INSTANCE_TIME,
                        Events.ORIGINAL_ALL_DAY,
                        Events.HAS_ALARM,
                        Events.HAS_ATTENDEE_DATA,
                    ),
                    listOf(
                        Events._SYNC_ID,
                        Events.ORIGINAL_SYNC_ID,
                        Events.SYNC_DATA1,
                        Events.SYNC_DATA2,
                        Events.UID_2445,
                        Events.TITLE,
                        Events.EVENT_LOCATION,
                        Events.DESCRIPTION,
                        Events.DURATION,
                        Events.EVENT_TIMEZONE,
                        Events.RRULE,
                        Events.RDATE,
                        Events.EXDATE,
                        Events.ORGANIZER,
                    ),
                ),
                FakeTable("reminders", listOf(Reminders.EVENT_ID, Reminders.MINUTES, Reminders.METHOD), emptyList()),
                FakeTable(
                    "attendees",
                    listOf(
                        Attendees.EVENT_ID,
                        Attendees.ATTENDEE_RELATIONSHIP,
                        Attendees.ATTENDEE_TYPE,
                        Attendees.ATTENDEE_STATUS,
                    ),
                    listOf(Attendees.ATTENDEE_EMAIL, Attendees.ATTENDEE_NAME),
                ),
            )
    }
}
