package io.github.michaelmassoni.tessera.calendar.data

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.net.Uri
import android.provider.CalendarContract
import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import android.provider.CalendarContract.Reminders
import io.github.michaelmassoni.tessera.calendar.engine.Answer
import io.github.michaelmassoni.tessera.calendar.engine.AttendeeRow
import io.github.michaelmassoni.tessera.calendar.engine.CalendarInfo
import io.github.michaelmassoni.tessera.calendar.engine.EventDraft
import io.github.michaelmassoni.tessera.calendar.engine.Instance
import io.github.michaelmassoni.tessera.calendar.engine.Scope
import io.github.michaelmassoni.tessera.calendar.engine.SeriesSplit
import io.github.michaelmassoni.tessera.calendar.sync.CalendarAccounts
import io.github.michaelmassoni.tessera.calendar.sync.CalendarSync

/** Reads and writes the system calendar database. Blocking: call off the main thread. */
class CalendarRepository(
    private val resolver: ContentResolver,
) {
    fun calendars(): List<CalendarInfo> {
        val list = mutableListOf<CalendarInfo>()
        resolver
            .query(
                Calendars.CONTENT_URI,
                arrayOf(
                    Calendars._ID,
                    Calendars.CALENDAR_DISPLAY_NAME,
                    Calendars.ACCOUNT_NAME,
                    Calendars.ACCOUNT_TYPE,
                    Calendars.CALENDAR_COLOR,
                    Calendars.VISIBLE,
                    Calendars.CALENDAR_ACCESS_LEVEL,
                    Calendars.OWNER_ACCOUNT,
                    // Tessera's own: the addresses, and whether the server sends answers (CalendarSync.learnAddresses).
                    Calendars.CAL_SYNC3,
                    Calendars.CAL_SYNC4,
                    // A synced calendar's address (CalendarAccounts, and DAVx5).
                    Calendars.NAME,
                ),
                null,
                null,
                "${Calendars.ACCOUNT_NAME}, ${Calendars.CALENDAR_DISPLAY_NAME}",
            )?.use { c ->
                while (c.moveToNext()) {
                    val tessera = c.getString(3) == CalendarAccounts.ACCOUNT_TYPE
                    list +=
                        CalendarInfo(
                            id = c.getLong(0),
                            name = c.getString(1).orEmpty(),
                            accountName = c.getString(2).orEmpty(),
                            accountType = c.getString(3).orEmpty(),
                            color = c.getInt(4),
                            visible = c.getInt(5) != 0,
                            writable = c.getInt(6) >= Calendars.CAL_ACCESS_CONTRIBUTOR,
                            addresses =
                                (if (tessera) c.getString(8).orEmpty().split(',') else listOf(c.getString(7).orEmpty()))
                                    .map { it.trim().lowercase() }
                                    .filter { '@' in it }
                                    .toSet(),
                            sendsAnswers = if (tessera) c.getString(9)?.let { it == "1" } else null,
                            birthdays = c.getString(10).orEmpty().contains("contact_birthdays"),
                        )
                }
            }
        return list
    }

    /**
     * Creates the local device calendar when no writable calendar exists. Inserting a calendar is
     * a sync-adapter operation, allowed for ACCOUNT_TYPE_LOCAL.
     */
    fun ensureWritableCalendar(
        name: String,
        color: Int,
    ) {
        if (calendars().any { it.writable }) return
        val uri =
            Calendars.CONTENT_URI
                .buildUpon()
                .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
                .appendQueryParameter(Calendars.ACCOUNT_NAME, LOCAL_ACCOUNT)
                .appendQueryParameter(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
                .build()
        resolver.insert(
            uri,
            ContentValues().apply {
                put(Calendars.ACCOUNT_NAME, LOCAL_ACCOUNT)
                put(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
                put(Calendars.NAME, name)
                put(Calendars.CALENDAR_DISPLAY_NAME, name)
                put(Calendars.CALENDAR_COLOR, color)
                put(Calendars.CALENDAR_ACCESS_LEVEL, Calendars.CAL_ACCESS_OWNER)
                put(Calendars.OWNER_ACCOUNT, LOCAL_ACCOUNT)
                put(Calendars.VISIBLE, 1)
                put(Calendars.SYNC_EVENTS, 1)
                put(
                    Calendars.CALENDAR_TIME_ZONE,
                    java.util.TimeZone
                        .getDefault()
                        .id,
                )
            },
        )
    }

    fun setVisible(
        calendarId: Long,
        visible: Boolean,
    ) {
        resolver.update(
            ContentUris.withAppendedId(Calendars.CONTENT_URI, calendarId),
            ContentValues().apply { put(Calendars.VISIBLE, if (visible) 1 else 0) },
            null,
            null,
        )
    }

    /**
     * Sets a calendar's colour. Only the account's sync adapter may, so this writes as it; a
     * Tessera-synced calendar is also marked for sending to the server. Another account's own
     * sync (DAVx5, Google) may later put its colour back.
     */
    fun setColor(
        calendar: CalendarInfo,
        color: Int,
    ) {
        val uri =
            Calendars.CONTENT_URI
                .buildUpon()
                .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
                .appendQueryParameter(Calendars.ACCOUNT_NAME, calendar.accountName)
                .appendQueryParameter(Calendars.ACCOUNT_TYPE, calendar.accountType)
                .build()
        resolver.update(
            ContentUris.withAppendedId(uri, calendar.id),
            ContentValues().apply {
                put(Calendars.CALENDAR_COLOR, color)
                if (calendar.accountType == CalendarAccounts.ACCOUNT_TYPE) put(Calendars.CAL_SYNC2, CalendarSync.COLOR_DIRTY)
            },
            null,
            null,
        )
    }

    /**
     * Instances in [begin, end) of visible calendars whose title, description, location or
     * attendees contain [query]: the provider's own search (`Instances.CONTENT_SEARCH_URI`).
     */
    fun search(
        query: String,
        begin: Long,
        end: Long,
    ): List<Instance> {
        val uri =
            Instances.CONTENT_SEARCH_URI
                .buildUpon()
                .also {
                    ContentUris.appendId(it, begin)
                    ContentUris.appendId(it, end)
                    it.appendPath(query)
                }.build()
        return query(uri)
    }

    /** Instances overlapping [begin, end) in visible calendars. */
    fun instances(
        begin: Long,
        end: Long,
    ): List<Instance> {
        val uri =
            Instances.CONTENT_URI
                .buildUpon()
                .also {
                    ContentUris.appendId(it, begin)
                    ContentUris.appendId(it, end)
                }.build()
        return query(uri)
    }

    private fun query(uri: android.net.Uri): List<Instance> {
        val list = mutableListOf<Instance>()
        resolver
            .query(
                uri,
                arrayOf(
                    Instances.EVENT_ID,
                    Instances.BEGIN,
                    Instances.END,
                    Instances.TITLE,
                    Instances.ALL_DAY,
                    Instances.DISPLAY_COLOR,
                    Instances.CALENDAR_ID,
                    Instances.EVENT_LOCATION,
                    Instances.RRULE,
                ),
                "${Instances.VISIBLE} = 1",
                null,
                "${Instances.BEGIN} ASC",
            )?.use { c ->
                while (c.moveToNext()) {
                    list +=
                        Instance(
                            eventId = c.getLong(0),
                            begin = c.getLong(1),
                            end = c.getLong(2),
                            title = c.getString(3).orEmpty(),
                            allDay = c.getInt(4) != 0,
                            color = c.getInt(5),
                            calendarId = c.getLong(6),
                            location = c.getString(7).orEmpty(),
                            rrule = c.getString(8),
                        )
                }
            }
        return list
    }

    fun event(id: Long): EventDraft? {
        val draft =
            resolver
                .query(
                    ContentUris.withAppendedId(Events.CONTENT_URI, id),
                    arrayOf(
                        Events.CALENDAR_ID,
                        Events.TITLE,
                        Events.ALL_DAY,
                        Events.DTSTART,
                        Events.DTEND,
                        Events.DURATION,
                        Events.EVENT_TIMEZONE,
                        Events.EVENT_LOCATION,
                        Events.DESCRIPTION,
                        Events.RRULE,
                        Events.EXDATE,
                    ),
                    null,
                    null,
                    null,
                )?.use { c ->
                    if (!c.moveToFirst()) return@use null
                    val start = c.getLong(3)
                    val end = if (c.isNull(4)) start + durationMillis(c.getString(5)) else c.getLong(4)
                    EventDraft(
                        id = id,
                        calendarId = c.getLong(0),
                        title = c.getString(1).orEmpty(),
                        allDay = c.getInt(2) != 0,
                        start = start,
                        end = end,
                        timeZone = c.getString(6) ?: "UTC",
                        location = c.getString(7).orEmpty(),
                        description = c.getString(8).orEmpty(),
                        rrule = c.getString(9),
                        exdate = c.getString(10),
                    )
                } ?: return null
        val reminders = mutableListOf<Int>()
        resolver
            .query(Reminders.CONTENT_URI, arrayOf(Reminders.MINUTES), "${Reminders.EVENT_ID} = ?", arrayOf(id.toString()), null)
            ?.use { c -> while (c.moveToNext()) reminders += c.getInt(0) }
        return draft.copy(reminders = reminders.distinct().sorted())
    }

    /** Everyone invited to event [id], and its organiser. */
    fun attendees(id: Long): List<AttendeeRow> {
        val out = mutableListOf<AttendeeRow>()
        resolver
            .query(
                Attendees.CONTENT_URI,
                arrayOf(
                    Attendees.ATTENDEE_EMAIL,
                    Attendees.ATTENDEE_NAME,
                    Attendees.ATTENDEE_RELATIONSHIP,
                    Attendees.ATTENDEE_TYPE,
                    Attendees.ATTENDEE_STATUS,
                ),
                "${Attendees.EVENT_ID} = ?",
                arrayOf(id.toString()),
                null,
            )?.use { c ->
                while (c.moveToNext()) {
                    out +=
                        AttendeeRow(
                            c.getString(0).orEmpty(),
                            c.getString(1).orEmpty(),
                            c.getInt(2) == Attendees.RELATIONSHIP_ORGANIZER,
                            c.getInt(3),
                            c.getInt(4),
                        )
                }
            }
        return out
    }

    /** Answers the invitation to event [id] as [email]. The account's sync sends it. @return whether it was saved. */
    fun answer(
        id: Long,
        email: String,
        answer: Answer,
    ): Boolean {
        val rows = mutableListOf<Long>()
        resolver
            .query(
                Attendees.CONTENT_URI,
                arrayOf(Attendees._ID, Attendees.ATTENDEE_EMAIL, Attendees.ATTENDEE_RELATIONSHIP),
                "${Attendees.EVENT_ID} = ?",
                arrayOf(id.toString()),
                null,
            )?.use { c ->
                while (c.moveToNext()) {
                    if (c.getString(1).equals(email, ignoreCase = true) &&
                        c.getInt(2) != Attendees.RELATIONSHIP_ORGANIZER
                    ) {
                        rows += c.getLong(0)
                    }
                }
            }
        return rows.sumOf {
            resolver.update(
                ContentUris.withAppendedId(Attendees.CONTENT_URI, it),
                ContentValues().apply { put(Attendees.ATTENDEE_STATUS, answer.status) },
                null,
                null,
            )
        } > 0
    }

    /** Inserts or updates [draft] and replaces its reminders. @return the event id. */
    fun save(draft: EventDraft): Long {
        val values =
            ContentValues().apply {
                put(Events.CALENDAR_ID, draft.calendarId)
                put(Events.TITLE, draft.title)
                put(Events.ALL_DAY, if (draft.allDay) 1 else 0)
                put(Events.DTSTART, draft.start)
                put(Events.EVENT_TIMEZONE, if (draft.allDay) "UTC" else draft.timeZone)
                put(Events.EVENT_LOCATION, draft.location)
                put(Events.DESCRIPTION, draft.description)
                put(Events.RRULE, draft.rrule)
                put(Events.HAS_ALARM, if (draft.reminders.isEmpty()) 0 else 1)
                // Repeating events store a duration instead of an end time.
                // The provider only re-expands a repeating event when its times, rule and exclusions
                // are updated together, so they always are.
                if (draft.rrule != null) {
                    put(Events.EXDATE, draft.exdate)
                    putNull(Events.DTEND)
                    put(Events.DURATION, rfcDuration(draft.end - draft.start, draft.allDay))
                } else {
                    put(Events.DTEND, draft.end)
                    putNull(Events.DURATION)
                    putNull(Events.EXDATE)
                }
            }
        val id =
            if (draft.id == null) {
                ContentUris.parseId(resolver.insert(Events.CONTENT_URI, values) ?: error("Insert failed"))
            } else {
                resolver.update(ContentUris.withAppendedId(Events.CONTENT_URI, draft.id), values, null, null)
                resolver.delete(Reminders.CONTENT_URI, "${Reminders.EVENT_ID} = ?", arrayOf(draft.id.toString()))
                draft.id
            }
        draft.reminders.distinct().forEach { minutes ->
            resolver.insert(
                Reminders.CONTENT_URI,
                ContentValues().apply {
                    put(Reminders.EVENT_ID, id)
                    put(Reminders.MINUTES, minutes)
                    put(Reminders.METHOD, Reminders.METHOD_ALERT)
                },
            )
        }
        return id
    }

    /**
     * Leaves the occurrence at [instanceBegin] out of [series] (an EXDATE). Used to delete one
     * occurrence, and, with a separate event in its place, to change one. Exception rows
     * (CONTENT_EXCEPTION_URI) aren't used: on a local calendar the provider then stops showing the
     * series' other occurrences.
     */
    fun excludeOccurrence(
        series: EventDraft,
        instanceBegin: Long,
    ) {
        save(series.copy(exdate = SeriesSplit.exclude(series.exdate, instanceBegin)))
    }

    /** How many occurrences of [seriesId] begin before [instanceBegin]. */
    fun occurrencesBefore(
        seriesId: Long,
        seriesStart: Long,
        instanceBegin: Long,
    ): Int {
        if (instanceBegin <= seriesStart) return 0
        val uri =
            Instances.CONTENT_URI
                .buildUpon()
                .also {
                    ContentUris.appendId(it, seriesStart)
                    ContentUris.appendId(it, instanceBegin - 1)
                }.build()
        return resolver
            .query(
                uri,
                arrayOf(Instances.BEGIN),
                "${Instances.EVENT_ID} = ? AND ${Instances.BEGIN} < ?",
                arrayOf(seriesId.toString(), instanceBegin.toString()),
                null,
            )?.use { it.count } ?: 0
    }

    /** Ends [series] before the occurrence at [instanceBegin] (for "this and following"). */
    fun endSeriesBefore(
        series: EventDraft,
        instanceBegin: Long,
    ) {
        val rrule = series.rrule ?: return
        save(series.copy(rrule = SeriesSplit.endBefore(rrule, instanceBegin, series.allDay)))
    }

    fun delete(id: Long) {
        // A series' changed occurrences would stay on screen until the next sync: the provider leaves
        // those that have been synced to the sync adapter. Other accounts' adapters see to their own.
        resolver.delete(
            Events.CONTENT_URI,
            "${Events.ORIGINAL_ID} = ? AND ${Events.ACCOUNT_TYPE} = ?",
            arrayOf(id.toString(), CalendarAccounts.ACCOUNT_TYPE),
        )
        resolver.delete(ContentUris.withAppendedId(Events.CONTENT_URI, id), null, null)
    }

    fun eventUri(id: Long): Uri = ContentUris.withAppendedId(Events.CONTENT_URI, id)

    companion object {
        const val LOCAL_ACCOUNT = "Tessera"

        /** "P3600S", or "P2D" for all-day events, as CalendarContract expects. */
        fun rfcDuration(
            millis: Long,
            allDay: Boolean,
        ): String {
            val seconds = (millis / 1000).coerceAtLeast(0)
            return if (allDay) "P${(seconds / 86_400).coerceAtLeast(1)}D" else "P${seconds}S"
        }

        /** Parses "P3600S", "PT1H", "P1D", "P1W" (the forms the provider uses). */
        fun durationMillis(value: String?): Long {
            if (value.isNullOrBlank()) return 0
            Regex("^P(\\d+)W$").find(value)?.let { return it.groupValues[1].toLong() * 7 * 86_400_000 }
            Regex("^P(\\d+)D$").find(value)?.let { return it.groupValues[1].toLong() * 86_400_000 }
            Regex("^P(\\d+)S$").find(value)?.let { return it.groupValues[1].toLong() * 1000 }
            return runCatching {
                java.time.Duration
                    .parse(value)
                    .toMillis()
            }.getOrDefault(0)
        }
    }
}
