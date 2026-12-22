package io.github.michaelmassoni.tessera.calendar.data

import android.Manifest
import android.content.ContentProviderOperation
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.Data
import androidx.core.content.edit
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.michaelmassoni.tessera.calendar.R
import io.github.michaelmassoni.tessera.calendar.engine.Birthday
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.ZoneOffset

/**
 * The Birthdays calendar (docs/calendar.md, Birthdays): a yearly event for each contact with a birthday, in a
 * calendar of its own on this phone, so other calendar apps and the widgets show them too. The contacts are
 * only ever read. Blocking: call off the main thread.
 */
class BirthdayCalendar(
    private val resolver: ContentResolver,
    private val calendarName: String,
    private val color: Int,
    private val title: (String) -> String,
    private val born: (Int) -> String,
) {
    private data class Row(
        val title: String,
        val start: Long,
        val rrule: String,
        val description: String,
    )

    /** Makes the events match the contacts, writing only what changed. */
    fun update() {
        // Null when the contacts can't be read: not the same as having none.
        val birthdays = birthdays() ?: return
        val calendar = id() ?: create()
        val have = events(calendar)
        val want =
            birthdays.associate {
                it.key to
                    Row(
                        title(it.name),
                        it.first
                            .atStartOfDay(ZoneOffset.UTC)
                            .toInstant()
                            .toEpochMilli(),
                        it.rrule,
                        it.year?.let(born).orEmpty(),
                    )
            }
        val operations = mutableListOf<ContentProviderOperation>()
        for ((id, key, row) in have) {
            val event = ContentUris.withAppendedId(own(Events.CONTENT_URI), id)
            if (want[key] != row) operations += ContentProviderOperation.newDelete(event).build()
        }
        val kept = have.filter { (_, key, row) -> want[key] == row }.mapTo(mutableSetOf()) { it.second }
        for ((key, row) in want) {
            if (key in kept) continue
            operations +=
                ContentProviderOperation
                    .newInsert(own(Events.CONTENT_URI))
                    .withValues(values(calendar, key, row))
                    .build()
        }
        operations.chunked(BATCH).forEach { resolver.applyBatch(CalendarContract.AUTHORITY, ArrayList(it)) }
    }

    /** Takes the calendar away, with its events. */
    fun remove() {
        id()?.let { resolver.delete(ContentUris.withAppendedId(own(Calendars.CONTENT_URI), it), null, null) }
    }

    private fun birthdays(): List<Birthday>? {
        val found = mutableListOf<Birthday>()
        resolver
            .query(
                Data.CONTENT_URI,
                arrayOf(Data.LOOKUP_KEY, Data.DISPLAY_NAME_PRIMARY, Event.START_DATE),
                "${Data.MIMETYPE} = ? AND ${Event.TYPE} = ?",
                arrayOf(Event.CONTENT_ITEM_TYPE, Event.TYPE_BIRTHDAY.toString()),
                Data._ID,
            )?.use { c ->
                while (c.moveToNext()) {
                    Birthday.of(c.getString(0) ?: continue, c.getString(1).orEmpty(), c.getString(2).orEmpty())?.let { found += it }
                }
            } ?: return null
        return Birthday.distinct(found)
    }

    private fun id(): Long? =
        resolver
            .query(
                Calendars.CONTENT_URI,
                arrayOf(Calendars._ID),
                "${Calendars.ACCOUNT_NAME} = ? AND ${Calendars.ACCOUNT_TYPE} = ?",
                arrayOf(ACCOUNT, CalendarContract.ACCOUNT_TYPE_LOCAL),
                null,
            )?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }

    private fun create(): Long {
        val values =
            ContentValues().apply {
                put(Calendars.ACCOUNT_NAME, ACCOUNT)
                put(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
                put(Calendars.NAME, calendarName)
                put(Calendars.CALENDAR_DISPLAY_NAME, calendarName)
                put(Calendars.CALENDAR_COLOR, color)
                // Birthdays are changed in the contact, so nothing can be added or edited here.
                put(Calendars.CALENDAR_ACCESS_LEVEL, Calendars.CAL_ACCESS_READ)
                put(Calendars.OWNER_ACCOUNT, ACCOUNT)
                put(Calendars.VISIBLE, 1)
                put(Calendars.SYNC_EVENTS, 1)
            }
        return ContentUris.parseId(resolver.insert(own(Calendars.CONTENT_URI), values) ?: error("Can't make the Birthdays calendar"))
    }

    private fun events(calendar: Long): List<Triple<Long, String, Row>> {
        val found = mutableListOf<Triple<Long, String, Row>>()
        resolver
            .query(
                Events.CONTENT_URI,
                arrayOf(Events._ID, Events._SYNC_ID, Events.TITLE, Events.DTSTART, Events.RRULE, Events.DESCRIPTION),
                "${Events.CALENDAR_ID} = ?",
                arrayOf(calendar.toString()),
                null,
            )?.use { c ->
                while (c.moveToNext()) {
                    val row = Row(c.getString(2).orEmpty(), c.getLong(3), c.getString(4).orEmpty(), c.getString(5).orEmpty())
                    found += Triple(c.getLong(0), c.getString(1).orEmpty(), row)
                }
            }
        return found
    }

    private fun values(
        calendar: Long,
        key: String,
        row: Row,
    ) = ContentValues().apply {
        put(Events.CALENDAR_ID, calendar)
        put(Events._SYNC_ID, key)
        put(Events.TITLE, row.title)
        put(Events.DESCRIPTION, row.description)
        put(Events.ALL_DAY, 1)
        put(Events.DTSTART, row.start)
        put(Events.DURATION, "P1D")
        put(Events.EVENT_TIMEZONE, "UTC")
        put(Events.RRULE, row.rrule)
        // A birthday doesn't make anyone busy.
        put(Events.AVAILABILITY, Events.AVAILABILITY_FREE)
    }

    /** As the calendar's own sync, which alone may make calendars and set sync ids. */
    private fun own(uri: Uri): Uri =
        uri
            .buildUpon()
            .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
            .appendQueryParameter(Calendars.ACCOUNT_NAME, ACCOUNT)
            .appendQueryParameter(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            .build()

    companion object {
        /** The local account it's in, which tells it from other calendars. */
        const val ACCOUNT = "Tessera birthdays"
        private const val BATCH = 100
        private const val PREFS = "birthdays"
        private const val ON = "on"
        private const val WORK = "birthdays-watch"

        fun allowed(context: Context) =
            listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CALENDAR)
                .all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

        /** Turned on, and still allowed to read contacts. */
        fun isOn(context: Context) = prefs(context).getBoolean(ON, false) && allowed(context)

        @Synchronized
        fun set(
            context: Context,
            on: Boolean,
        ) {
            prefs(context).edit { putBoolean(ON, on) }
            if (on) {
                refresh(context)
                watch(context)
            } else {
                WorkManager.getInstance(context).cancelUniqueWork(WORK)
                of(context).remove()
            }
        }

        /** Brings the calendar up to date, if it's on. One at a time: two at once could make two calendars. */
        @Synchronized
        fun refresh(context: Context) {
            if (isOn(context)) of(context).update()
        }

        /**
         * Runs when a contact changes, even with Calendar closed. Content-triggered work runs once, so each run
         * sets up the next (as the widgets do, CalendarWidgets.watch).
         */
        fun watch(
            context: Context,
            policy: ExistingWorkPolicy = ExistingWorkPolicy.KEEP,
        ) {
            if (!isOn(context)) return
            val request =
                OneTimeWorkRequestBuilder<BirthdayWorker>()
                    .setConstraints(
                        Constraints
                            .Builder()
                            .addContentUriTrigger(ContactsContract.AUTHORITY_URI, true)
                            .setTriggerContentUpdateDelay(Duration.ofSeconds(5))
                            .setTriggerContentMaxDelay(Duration.ofMinutes(1))
                            .build(),
                    ).build()
            WorkManager.getInstance(context).enqueueUniqueWork(WORK, policy, request)
        }

        private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        private fun of(context: Context) =
            BirthdayCalendar(
                context.contentResolver,
                context.getString(R.string.birthdays),
                context.getColor(R.color.birthdays_calendar),
                { context.getString(R.string.birthday_title, it) },
                { context.getString(R.string.birthday_born, it.toString()) },
            )
    }
}

/** A contact changed: brings the Birthdays calendar up to date, and watches for the next change. */
class BirthdayWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result =
        withContext(Dispatchers.IO) {
            val done = runCatching { BirthdayCalendar.refresh(applicationContext) }
            BirthdayCalendar.watch(applicationContext, ExistingWorkPolicy.APPEND_OR_REPLACE)
            done.exceptionOrNull()?.let { android.util.Log.w("TesseraCalendar", "Couldn't update birthdays", it) }
            Result.success()
        }
}
