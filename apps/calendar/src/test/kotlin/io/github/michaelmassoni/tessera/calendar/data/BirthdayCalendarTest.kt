package io.github.michaelmassoni.tessera.calendar.data

import android.content.ContentValues
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.Data
import io.github.michaelmassoni.tessera.core.dav.testing.FakeProvider
import io.github.michaelmassoni.tessera.core.dav.testing.FakeTable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** The Birthdays calendar, from a pretend contacts database to a pretend calendar one. */
@RunWith(RobolectricTestRunner::class)
class BirthdayCalendarTest {
    private lateinit var contacts: FakeProvider
    private lateinit var provider: FakeProvider
    private lateinit var birthdays: BirthdayCalendar

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        contacts =
            FakeProvider.register(
                context,
                ContactsContract.AUTHORITY,
                FakeProvider(
                    listOf(
                        FakeTable(
                            "data",
                            emptyList(),
                            listOf(Data.LOOKUP_KEY, Data.DISPLAY_NAME_PRIMARY, Data.MIMETYPE, Event.START_DATE, Event.TYPE),
                        ),
                    ),
                ),
            )
        provider =
            FakeProvider.register(
                context,
                CalendarContract.AUTHORITY,
                FakeProvider(
                    listOf(
                        FakeTable(
                            "calendars",
                            listOf(
                                Calendars.CALENDAR_COLOR,
                                Calendars.CALENDAR_ACCESS_LEVEL,
                                Calendars.VISIBLE,
                                Calendars.SYNC_EVENTS,
                            ),
                            listOf(
                                Calendars.ACCOUNT_NAME,
                                Calendars.ACCOUNT_TYPE,
                                Calendars.NAME,
                                Calendars.CALENDAR_DISPLAY_NAME,
                                Calendars.OWNER_ACCOUNT,
                            ),
                        ),
                        FakeTable(
                            "events",
                            listOf(Events.CALENDAR_ID, Events.ALL_DAY, Events.DTSTART, Events.AVAILABILITY),
                            listOf(
                                Events._SYNC_ID,
                                Events.TITLE,
                                Events.DESCRIPTION,
                                Events.DURATION,
                                Events.EVENT_TIMEZONE,
                                Events.RRULE,
                            ),
                        ),
                    ),
                ),
            )
        birthdays = BirthdayCalendar(context.contentResolver, "Birthdays", 1, { "$it's birthday" }, { "Born in $it" })
    }

    private fun contact(
        key: String,
        name: String,
        date: String,
        type: Int = Event.TYPE_BIRTHDAY,
    ) = contacts.insert(
        Data.CONTENT_URI,
        ContentValues().apply {
            put(Data.LOOKUP_KEY, key)
            put(Data.DISPLAY_NAME_PRIMARY, name)
            put(Data.MIMETYPE, Event.CONTENT_ITEM_TYPE)
            put(Event.START_DATE, date)
            put(Event.TYPE, type)
        },
    )

    private fun events() = provider.rows("events")

    @Test
    fun `birthdays become yearly all-day events in a calendar nobody can edit`() {
        contact("a", "Grace", "1990-12-09")
        contact("b", "Ada", "2001-01-01", type = Event.TYPE_ANNIVERSARY)
        birthdays.update()
        val event = events().single()
        assertEquals("Grace's birthday", event[Events.TITLE])
        assertEquals("Born in 1990", event[Events.DESCRIPTION])
        assertEquals("FREQ=YEARLY", event[Events.RRULE])
        assertEquals("1", event[Events.ALL_DAY])
        assertEquals("660700800000", event[Events.DTSTART])
        assertEquals(Calendars.CAL_ACCESS_READ.toString(), provider.rows("calendars").single()[Calendars.CALENDAR_ACCESS_LEVEL])
    }

    @Test
    fun `only what changed is written again`() {
        contact("a", "Grace", "1990-12-09")
        contact("b", "Ada", "--12-10")
        contact("c", "Alan", "1912-06-23")
        birthdays.update()
        val before = events().associate { it[Events._SYNC_ID] to it["_id"] }
        birthdays.update()
        assertEquals(before, events().associate { it[Events._SYNC_ID] to it["_id"] })
        contacts.db.execSQL("UPDATE data SET ${Data.DISPLAY_NAME_PRIMARY} = 'Ada L' WHERE ${Data.LOOKUP_KEY} = 'b'")
        contacts.db.execSQL("DELETE FROM data WHERE ${Data.LOOKUP_KEY} = 'c'")
        birthdays.update()
        assertEquals(setOf("Grace's birthday", "Ada L's birthday"), events().map { it[Events.TITLE] }.toSet())
        assertEquals(before["a"], events().single { it[Events._SYNC_ID] == "a" }["_id"])
        assertEquals(1, provider.rows("calendars").size)
    }

    @Test
    fun `turning it off takes only its own calendar away`() {
        provider.insert(Calendars.CONTENT_URI, ContentValues().apply { put(Calendars.ACCOUNT_NAME, "Tessera") })
        birthdays.update()
        birthdays.remove()
        assertEquals(listOf<String?>("Tessera"), provider.rows("calendars").map { it[Calendars.ACCOUNT_NAME] })
        assertTrue(events().isEmpty())
    }
}
