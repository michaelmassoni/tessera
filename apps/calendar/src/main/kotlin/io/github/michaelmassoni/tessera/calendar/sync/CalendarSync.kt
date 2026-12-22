package io.github.michaelmassoni.tessera.calendar.sync

import android.accounts.Account
import android.content.ContentProviderOperation
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.provider.CalendarContract
import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Reminders
import io.github.michaelmassoni.tessera.calendar.engine.AttendeeRow
import io.github.michaelmassoni.tessera.calendar.engine.EventIcs
import io.github.michaelmassoni.tessera.calendar.engine.EventResource
import io.github.michaelmassoni.tessera.calendar.engine.EventRow
import io.github.michaelmassoni.tessera.core.dav.Dav
import io.github.michaelmassoni.tessera.core.dav.DavClient
import io.github.michaelmassoni.tessera.core.dav.DavKind
import io.github.michaelmassoni.tessera.core.dav.SyncException
import io.github.michaelmassoni.tessera.core.dav.SyncProblem
import io.github.michaelmassoni.tessera.core.dav.SyncProblems
import io.github.michaelmassoni.tessera.core.dav.isDeleted
import io.github.michaelmassoni.tessera.core.dav.isSuccess
import io.github.michaelmassoni.tessera.core.dav.stopsSync
import java.net.URI
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import android.icu.util.TimeZone as IcuTimeZone

/**
 * Syncs the account's calendars with the server: local changes go up first (new, changed and
 * deleted events, and calendar colours), then the server's changes come down. On a conflict (the
 * server's copy changed since this phone last saw it) the server's version wins. What the server
 * refuses stays here, still to be sent, while the rest syncs; the sync then ends with that problem.
 *
 * Rows are written as the sync adapter, so the provider doesn't mark them dirty again. Each
 * event's resource name is its _SYNC_ID, its ETag SYNC_DATA1 and the server's text SYNC_DATA2
 * (written back with only what changed, so other apps' properties survive).
 */
class CalendarSync(
    private val context: Context,
    private val account: Account,
    private val client: DavClient,
) {
    private val resolver: ContentResolver = context.contentResolver
    private val ics = EventIcs(ZoneId.systemDefault()) { name -> IcuTimeZone.getIDForWindowsID(name, null) }
    private val eventsUri = CalendarAccounts.asSyncAdapter(Events.CONTENT_URI, account)
    private val calendarsUri = CalendarAccounts.asSyncAdapter(Calendars.CONTENT_URI, account)
    private val problems = SyncProblems()

    private data class LocalCalendar(
        val id: Long,
        val href: String,
        val token: String?,
        val color: Int,
        val colorDirty: Boolean,
    )

    fun syncAll() {
        val home = CalendarDavStore(context).account?.home
        val remote = runCatching { home?.let { client.calendars(it, "VEVENT") } }.getOrNull()
        val _ = runCatching { home?.let(::learnAddresses) }
        for (cal in localCalendars()) {
            problems.carryOn {
                remote?.firstOrNull { sameHref(it.href, cal.href) }?.let { r -> refreshCalendar(cal, r.displayName, r.color, r.writable) }
                syncCalendar(cal)
            }
        }
        problems.report()
    }

    /**
     * Keeps with each calendar which addresses are the person's own, so invitations can be answered, and
     * whether the server passes answers on. Asked once a day.
     */
    private fun learnAddresses(home: String) {
        val today = LocalDate.now().toString()
        val known =
            resolver
                .query(
                    calendarsUri,
                    arrayOf(Calendars.CAL_SYNC5),
                    "${Calendars.ACCOUNT_NAME} = ? AND ${Calendars.ACCOUNT_TYPE} = ?",
                    arrayOf(account.name, account.type),
                    null,
                )?.use { c -> generateSequence { if (c.moveToNext()) c.getString(0).orEmpty() else null }.toList() }
                .orEmpty()
        if (known.all { it == today }) return
        val addresses = client.emailAddresses(home)
        val values =
            ContentValues().apply {
                put(Calendars.CAL_SYNC3, addresses.joinToString(","))
                put(Calendars.CAL_SYNC4, if (client.sendsAnswers(home)) "1" else "0")
                put(Calendars.CAL_SYNC5, today)
            }
        resolver.update(
            calendarsUri,
            values,
            "${Calendars.ACCOUNT_NAME} = ? AND ${Calendars.ACCOUNT_TYPE} = ?",
            arrayOf(account.name, account.type),
        )
    }

    private fun localCalendars(): List<LocalCalendar> {
        val out = mutableListOf<LocalCalendar>()
        resolver
            .query(
                calendarsUri,
                arrayOf(Calendars._ID, Calendars.NAME, Calendars.CAL_SYNC1, Calendars.CALENDAR_COLOR, Calendars.CAL_SYNC2),
                "${Calendars.ACCOUNT_NAME} = ? AND ${Calendars.ACCOUNT_TYPE} = ?",
                arrayOf(account.name, account.type),
                null,
            )?.use { c ->
                while (c.moveToNext()) {
                    out +=
                        LocalCalendar(c.getLong(0), c.getString(1) ?: continue, c.getString(2), c.getInt(3), c.getString(4) == COLOR_DIRTY)
                }
            }
        return out
    }

    /** The server's name, colour and access for a calendar (a local colour not yet sent wins). */
    private fun refreshCalendar(
        cal: LocalCalendar,
        name: String?,
        color: String?,
        writable: Boolean?,
    ) {
        val values = ContentValues()
        name?.let { values.put(Calendars.CALENDAR_DISPLAY_NAME, it) }
        if (!cal.colorDirty) Dav.color(color)?.let { values.put(Calendars.CALENDAR_COLOR, it) }
        writable?.let { values.put(Calendars.CALENDAR_ACCESS_LEVEL, if (it) Calendars.CAL_ACCESS_OWNER else Calendars.CAL_ACCESS_READ) }
        if (values.size() > 0) resolver.update(ContentUris.withAppendedId(calendarsUri, cal.id), values, null, null)
    }

    private fun syncCalendar(cal: LocalCalendar) {
        if (cal.colorDirty && client.setColor(cal.href, cal.color)) {
            resolver.update(
                ContentUris.withAppendedId(calendarsUri, cal.id),
                ContentValues().apply { putNull(Calendars.CAL_SYNC2) },
                null,
                null,
            )
        }
        nameOccurrences(cal)
        val refetch = upload(cal)
        download(cal, refetch)
    }

    // ---- upload ----

    private data class LocalEvent(
        val id: Long,
        val name: String?,
        val originalId: Long?,
        val deleted: Boolean,
        val dirty: Boolean,
        val etag: String?,
        val raw: String?,
        val uid: String?,
    )

    private val eventColumns =
        arrayOf(
            Events._ID,
            Events._SYNC_ID,
            Events.ORIGINAL_ID,
            Events.DELETED,
            Events.DIRTY,
            Events.SYNC_DATA1,
            Events.SYNC_DATA2,
            Events.UID_2445,
        )

    private fun Cursor.localEvent() =
        LocalEvent(
            id = getLong(0),
            name = getString(1),
            originalId = if (isNull(2)) null else getLong(2),
            deleted = getInt(3) != 0,
            dirty = getInt(4) != 0,
            etag = getString(5),
            raw = getString(6),
            uid = getString(7),
        )

    private fun events(
        selection: String,
        args: Array<String>,
    ): List<LocalEvent> {
        val out = mutableListOf<LocalEvent>()
        resolver.query(eventsUri, eventColumns, selection, args, null)?.use { c -> while (c.moveToNext()) out += c.localEvent() }
        return out
    }

    /**
     * Gives changed occurrences a sync id of their own where they have none (synced before 1.0.2).
     * Without one the provider takes a deleted occurrence for one the server never had, and removes
     * it without telling the sync: the series' own occurrence shows again, and the server keeps the changed one.
     */
    private fun nameOccurrences(cal: LocalCalendar) {
        val ids = mutableMapOf<Long, String>()
        resolver
            .query(
                eventsUri,
                arrayOf(Events._ID, Events.ORIGINAL_SYNC_ID, Events.ORIGINAL_INSTANCE_TIME),
                "${Events.CALENDAR_ID} = ? AND ${Events.ORIGINAL_ID} IS NOT NULL AND ${Events.ORIGINAL_SYNC_ID} IS NOT NULL AND " +
                    "${Events._SYNC_ID} IS NULL AND ${Events.DIRTY} = 0",
                arrayOf(cal.id.toString()),
                null,
            )?.use { c -> while (c.moveToNext()) ids[c.getLong(0)] = occurrenceId(c.getString(1), c.getLong(2)) }
        ids.forEach { (id, syncId) ->
            resolver.update(
                ContentUris.withAppendedId(eventsUri, id),
                ContentValues().apply { put(Events._SYNC_ID, syncId) },
                null,
                null,
            )
        }
    }

    private fun occurrenceId(
        name: String,
        originalTime: Long?,
    ) = "$name#$originalTime"

    /** Sends local changes; returns the resource names to fetch: changed on the server meanwhile, or not to be deleted. */
    private fun upload(cal: LocalCalendar): Set<String> {
        val refetch = mutableSetOf<String>()
        val dirty = events("${Events.CALENDAR_ID} = ? AND ${Events.DIRTY} = 1", arrayOf(cal.id.toString()))
        // A changed occurrence is sent as part of its series' resource.
        val mains = (dirty.filter { it.originalId == null }.map { it.id } + dirty.mapNotNull { it.originalId }).distinct()
        for (mainId in mains) {
            val main = events("${Events._ID} = ?", arrayOf(mainId.toString())).firstOrNull() ?: continue
            problems.carryOn { if (main.deleted) uploadDeletion(cal, main, refetch) else uploadEvent(cal, main, refetch) }
        }
        return refetch
    }

    private fun uploadDeletion(
        cal: LocalCalendar,
        event: LocalEvent,
        refetch: MutableSet<String>,
    ) {
        val reply = event.name?.let { client.delete(href(cal, it), null) }
        if (reply == null || reply.isDeleted) {
            deleteEvent(event)
            return
        }
        // Not allowed to delete it: it comes back. Otherwise it stays deleted here, to try again.
        if (reply.code == 403) refetch += event.name
        problems.refused("DELETE", reply)
    }

    private fun uploadEvent(
        cal: LocalCalendar,
        main: LocalEvent,
        refetch: MutableSet<String>,
    ) {
        val uid = main.uid ?: UUID.randomUUID().toString()
        val name = main.name ?: (URLEncoder.encode(uid, "UTF-8") + ".ics")
        val exceptions =
            events("${Events.ORIGINAL_ID} = ?", arrayOf(main.id.toString())).map { x ->
                x to readRow(x.id).let { if (x.deleted) it.copy(status = EventRow.CANCELED) else it }
            }
        val resource = EventResource(uid, readRow(main.id), exceptions.map { it.second })
        val text = ics.write(resource, main.raw, Instant.now())
        val reply = client.put(href(cal, name), text, main.name?.let { main.etag })
        when {
            reply.isSuccess -> {
                uploaded(main, resource, exceptions, name, reply.etag, text)
                // Without an ETag in the reply, fetch it to know the server's copy.
                if (reply.etag == null) refetch += name
            }

            reply.code == 412 || (reply.code == 409 && main.name != null) -> {
                answerAgain(cal, main, resource, name)
                refetch += name
            }

            // Refused (a read-only calendar, something in the event it won't take, an error): the edit stays, to be sent again.
            else -> {
                problems.refused("PUT", reply)
            }
        }
    }

    /**
     * The server's copy changed, and its version wins. But an answer to an invitation isn't lost for that,
     * as someone else answering first is enough to change it: it's given again on the server's version.
     */
    private fun answerAgain(
        cal: LocalCalendar,
        main: LocalEvent,
        resource: EventResource,
        name: String,
    ) {
        val answers = main.raw?.let { ics.onlyAnswers(resource, it, Instant.now()) } ?: return
        repeat(ANSWER_TRIES) { attempt ->
            val latest = client.fetch(cal.href, listOf(href(cal, name))).firstOrNull() ?: return
            // Null when the event or the invitation is gone: then there's nothing to answer.
            val text = latest.data?.let { ics.answer(it, answers, Instant.now()) } ?: return
            val reply = client.put(href(cal, name), text, latest.etag ?: return)
            if (reply.isSuccess) return
            // 412: changed yet again.
            if (reply.code != 412 || attempt == ANSWER_TRIES - 1) return problems.refused("PUT", reply)
        }
    }

    /** The server has [main] as it is here: its rows are clean, and a deleted occurrence becomes an EXDATE. */
    private fun uploaded(
        main: LocalEvent,
        resource: EventResource,
        exceptions: List<Pair<LocalEvent, EventRow>>,
        name: String,
        etag: String?,
        text: String,
    ) {
        val values =
            ContentValues().apply {
                put(Events._SYNC_ID, name)
                put(Events.UID_2445, resource.uid)
                put(Events.SYNC_DATA1, etag)
                put(Events.SYNC_DATA2, text)
                put(Events.DIRTY, 0)
                // The deleted occurrence's row goes, so the series' row has to leave it out. The
                // provider only works out a series' occurrences again from all its times together.
                if (exceptions.any { it.first.deleted }) putTimes(resource.main.copy(exdate = ics.exdates(resource)))
            }
        val operations = arrayListOf(ContentProviderOperation.newUpdate(eventUri(main.id)).withValues(values).build())
        exceptions.forEach { (x, row) ->
            operations +=
                if (x.deleted) {
                    ContentProviderOperation.newDelete(eventUri(x.id)).build()
                } else {
                    ContentProviderOperation
                        .newUpdate(eventUri(x.id))
                        .withValue(Events._SYNC_ID, occurrenceId(name, row.originalInstanceTime))
                        .withValue(Events.ORIGINAL_SYNC_ID, name)
                        .withValue(Events.DIRTY, 0)
                        .build()
                }
        }
        val _ = resolver.applyBatch(CalendarContract.AUTHORITY, operations)
    }

    private fun eventUri(id: Long) = ContentUris.withAppendedId(eventsUri, id)

    /** One event's columns, reminders and attendees as an [EventRow]. */
    private fun readRow(id: Long): EventRow {
        var row = EventRow()
        resolver
            .query(
                ContentUris.withAppendedId(eventsUri, id),
                arrayOf(
                    Events.TITLE,
                    Events.EVENT_LOCATION,
                    Events.DESCRIPTION,
                    Events.DTSTART,
                    Events.DTEND,
                    Events.DURATION,
                    Events.ALL_DAY,
                    Events.EVENT_TIMEZONE,
                    Events.RRULE,
                    Events.RDATE,
                    Events.EXDATE,
                    Events.STATUS,
                    Events.AVAILABILITY,
                    Events.ACCESS_LEVEL,
                    Events.ORGANIZER,
                    Events.ORIGINAL_INSTANCE_TIME,
                    Events.ORIGINAL_ALL_DAY,
                ),
                null,
                null,
                null,
            )?.use { c ->
                if (c.moveToFirst()) {
                    row =
                        EventRow(
                            title = c.getString(0).orEmpty(),
                            location = c.getString(1).orEmpty(),
                            description = c.getString(2).orEmpty(),
                            start = c.getLong(3),
                            end = if (c.isNull(4)) null else c.getLong(4),
                            duration = c.getString(5),
                            allDay = c.getInt(6) != 0,
                            timeZone = c.getString(7) ?: "UTC",
                            rrule = c.getString(8)?.ifBlank { null },
                            rdate = c.getString(9)?.ifBlank { null },
                            exdate = c.getString(10)?.ifBlank { null },
                            status = if (c.isNull(11)) null else c.getInt(11),
                            availability = c.getInt(12),
                            accessLevel = c.getInt(13),
                            organizer = c.getString(14)?.takeIf { it.contains('@') && it != account.name },
                            originalInstanceTime = if (c.isNull(15)) null else c.getLong(15),
                            originalAllDay = c.getInt(16) != 0,
                        )
                }
            }
        val reminders = mutableListOf<Int>()
        resolver
            .query(
                CalendarAccounts.asSyncAdapter(Reminders.CONTENT_URI, account),
                arrayOf(Reminders.MINUTES),
                "${Reminders.EVENT_ID} = ?",
                arrayOf(id.toString()),
                null,
            )?.use { c -> while (c.moveToNext()) reminders += c.getInt(0) }
        return row.copy(reminders = reminders.filter { it >= 0 }.distinct().sorted(), attendees = attendees(id))
    }

    private fun attendees(id: Long): List<AttendeeRow> {
        val out = mutableListOf<AttendeeRow>()
        resolver
            .query(
                CalendarAccounts.asSyncAdapter(Attendees.CONTENT_URI, account),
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
                    if (c.getInt(2) == Attendees.RELATIONSHIP_ORGANIZER) continue
                    out += AttendeeRow(c.getString(0).orEmpty(), c.getString(1).orEmpty(), false, c.getInt(3), c.getInt(4))
                }
            }
        return out
    }

    // ---- download ----

    private fun download(
        cal: LocalCalendar,
        refetch: Set<String>,
    ) {
        val local = HashMap<String, LocalEvent>()
        events("${Events.CALENDAR_ID} = ? AND ${Events.ORIGINAL_ID} IS NULL", arrayOf(cal.id.toString()))
            .forEach { e -> e.name?.let { local[it] = e } }
        // Still to be sent (refused, or edited just now): the server's copy doesn't replace these.
        val unsent =
            events(
                "${Events.CALENDAR_ID} = ? AND ${Events.DIRTY} = 1",
                arrayOf(cal.id.toString()),
            ).map { it.originalId ?: it.id }.toSet()
        val waiting = local.filterValues { it.id in unsent }.keys - refetch
        val changed = mutableSetOf<String>()
        val gone = mutableSetOf<String>()
        var token: String?
        val changes =
            try {
                client.changes(cal.href, cal.token)
            } catch (e: SyncException) {
                if (e.stopsSync) throw e
                null
            }
        if (changes != null) {
            for (r in changes.responses) {
                val name = nameOf(r.href)
                if (r.status == 404) {
                    gone += name
                } else if (local[name]?.etag != r.etag || r.etag == null) {
                    changed += name
                }
            }
            // A first listing names everything there is, so what it doesn't name was deleted.
            if (cal.token == null) gone += local.keys - changes.responses.map { nameOf(it.href) }.toSet()
            token = changes.syncToken
        } else {
            val onServer = client.etags(cal.href, DavKind.CalDav, "VEVENT").associate { nameOf(it.href) to it.etag }
            onServer.forEach { (name, etag) -> if (local[name]?.etag != etag || etag == null) changed += name }
            gone += local.keys - onServer.keys
            token = null
        }
        changed += refetch
        changed -= gone
        changed -= waiting
        gone -= waiting

        val cutoff = CalendarAccounts.pastDays(context).takeIf { it > 0 }?.let { System.currentTimeMillis() - it * 86_400_000L }
        val missing = changed.toMutableSet()
        if (changed.isNotEmpty()) {
            for (r in client.fetch(cal.href, changed.map { href(cal, it) })) {
                val name = nameOf(r.href)
                if (r.status == 404 || r.status == 410) {
                    missing -= name
                    gone += name
                    continue
                }
                val text = r.data ?: continue
                missing -= name
                val resource = ics.read(text) ?: continue
                val existing = local[name]
                if (cutoff != null && endsBefore(resource.main, cutoff)) {
                    existing?.let(::deleteEvent)
                    continue
                }
                store(cal, name, r.etag, text, resource, existing)
            }
        }
        // Not sent, though asked for: keep the old token, so the next sync asks again.
        if (missing.isNotEmpty() && changes != null) token = cal.token
        if (missing.any { it in refetch }) problems.add(SyncException(SyncProblem.Other, "no data"))
        gone.forEach { name -> local[name]?.let(::deleteEvent) }
        if (token != cal.token) {
            resolver.update(
                ContentUris.withAppendedId(calendarsUri, cal.id),
                ContentValues().apply { put(Calendars.CAL_SYNC1, token) },
                null,
                null,
            )
        }
    }

    /** Ends before [cutoff]: a single event, or a repeating one whose UNTIL is past. */
    private fun endsBefore(
        row: EventRow,
        cutoff: Long,
    ): Boolean {
        if (row.rrule == null && row.rdate == null) return (row.end ?: row.start) < cutoff
        val until =
            row.rrule
                ?.split(';')
                ?.firstOrNull { it.startsWith("UNTIL=") }
                ?.removePrefix("UNTIL=") ?: return false
        val day = until.take(8)
        return runCatching { java.time.LocalDate.parse(day, java.time.format.DateTimeFormatter.BASIC_ISO_DATE) }
            .getOrNull()
            ?.atStartOfDay(java.time.ZoneOffset.UTC)
            ?.toInstant()
            ?.toEpochMilli()
            ?.let { it < cutoff } ?: false
    }

    /** Writes the server's version of a resource: the event updated in place, its occurrences anew. */
    private fun store(
        cal: LocalCalendar,
        name: String,
        etag: String?,
        text: String,
        resource: EventResource,
        existing: LocalEvent?,
    ) {
        val values =
            rowValues(cal, resource.main).apply {
                put(Events._SYNC_ID, name)
                put(Events.UID_2445, resource.uid)
                put(Events.SYNC_DATA1, etag)
                put(Events.SYNC_DATA2, text)
                put(Events.DIRTY, 0)
                put(Events.DELETED, 0)
            }
        val id =
            if (existing != null) {
                resolver.update(ContentUris.withAppendedId(eventsUri, existing.id), values, null, null)
                existing.id
            } else {
                ContentUris.parseId(resolver.insert(eventsUri, values) ?: return)
            }
        replaceDetails(id, resource.main)
        resolver.delete(eventsUri, "${Events.ORIGINAL_ID} = ?", arrayOf(id.toString()))
        for (x in resource.exceptions) {
            val xv =
                rowValues(cal, x).apply {
                    put(Events._SYNC_ID, occurrenceId(name, x.originalInstanceTime))
                    put(Events.ORIGINAL_SYNC_ID, name)
                    put(Events.ORIGINAL_ID, id)
                    put(Events.ORIGINAL_INSTANCE_TIME, x.originalInstanceTime)
                    put(Events.ORIGINAL_ALL_DAY, if (x.originalAllDay) 1 else 0)
                    put(Events.DIRTY, 0)
                }
            val xid = resolver.insert(eventsUri, xv)?.let { ContentUris.parseId(it) } ?: continue
            replaceDetails(xid, x)
        }
    }

    private fun rowValues(
        cal: LocalCalendar,
        row: EventRow,
    ) = ContentValues().apply {
        put(Events.CALENDAR_ID, cal.id)
        put(Events.TITLE, row.title)
        put(Events.EVENT_LOCATION, row.location)
        put(Events.DESCRIPTION, row.description)
        putTimes(row)
        if (row.status == null) putNull(Events.STATUS) else put(Events.STATUS, row.status)
        put(Events.AVAILABILITY, row.availability)
        put(Events.ACCESS_LEVEL, row.accessLevel)
        put(Events.ORGANIZER, row.organizer ?: account.name)
        put(Events.HAS_ALARM, if (row.reminders.isEmpty()) 0 else 1)
        put(Events.HAS_ATTENDEE_DATA, 1)
    }

    private fun ContentValues.putTimes(row: EventRow) {
        put(Events.DTSTART, row.start)
        put(Events.ALL_DAY, if (row.allDay) 1 else 0)
        put(Events.EVENT_TIMEZONE, row.timeZone)
        if (row.end != null) {
            put(Events.DTEND, row.end)
            putNull(Events.DURATION)
        } else {
            putNull(Events.DTEND)
            put(Events.DURATION, row.duration)
        }
        put(Events.RRULE, row.rrule)
        put(Events.RDATE, row.rdate)
        put(Events.EXDATE, row.exdate)
    }

    private fun replaceDetails(
        id: Long,
        row: EventRow,
    ) {
        val reminders = CalendarAccounts.asSyncAdapter(Reminders.CONTENT_URI, account)
        val attendees = CalendarAccounts.asSyncAdapter(Attendees.CONTENT_URI, account)
        resolver.delete(reminders, "${Reminders.EVENT_ID} = ?", arrayOf(id.toString()))
        resolver.delete(attendees, "${Attendees.EVENT_ID} = ?", arrayOf(id.toString()))
        row.reminders.forEach { m ->
            resolver.insert(
                reminders,
                ContentValues().apply {
                    put(Reminders.EVENT_ID, id)
                    put(Reminders.MINUTES, m)
                    put(Reminders.METHOD, Reminders.METHOD_ALERT)
                },
            )
        }
        row.organizer?.let { org ->
            resolver.insert(
                attendees,
                ContentValues().apply {
                    put(Attendees.EVENT_ID, id)
                    put(Attendees.ATTENDEE_EMAIL, org)
                    put(Attendees.ATTENDEE_RELATIONSHIP, Attendees.RELATIONSHIP_ORGANIZER)
                },
            )
        }
        row.attendees.forEach { a ->
            resolver.insert(
                attendees,
                ContentValues().apply {
                    put(Attendees.EVENT_ID, id)
                    put(Attendees.ATTENDEE_EMAIL, a.email)
                    put(Attendees.ATTENDEE_NAME, a.name)
                    put(Attendees.ATTENDEE_RELATIONSHIP, Attendees.RELATIONSHIP_ATTENDEE)
                    put(Attendees.ATTENDEE_TYPE, a.type)
                    put(Attendees.ATTENDEE_STATUS, a.status)
                },
            )
        }
    }

    /** Removes an event and its changed occurrences from the phone (as the sync adapter: for good). */
    private fun deleteEvent(e: LocalEvent) {
        resolver.delete(eventsUri, "${Events.ORIGINAL_ID} = ?", arrayOf(e.id.toString()))
        resolver.delete(ContentUris.withAppendedId(eventsUri, e.id), null, null)
    }

    private fun href(
        cal: LocalCalendar,
        name: String,
    ) = Dav.resolve(if (cal.href.endsWith("/")) cal.href else "${cal.href}/", name)

    private fun nameOf(href: String) = URI(href).rawPath.trimEnd('/').substringAfterLast('/')

    private fun sameHref(
        a: String,
        b: String,
    ) = runCatching { URI(a).path.trimEnd('/') == URI(b).path.trimEnd('/') }.getOrDefault(a == b)

    companion object {
        private const val ANSWER_TRIES = 3

        /** CAL_SYNC2 on a calendar whose colour was changed here and not yet sent. */
        const val COLOR_DIRTY = "color"
    }
}
