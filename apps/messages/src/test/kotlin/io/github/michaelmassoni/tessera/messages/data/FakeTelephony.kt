package io.github.michaelmassoni.tessera.messages.data

import android.app.Application
import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.Telephony
import android.telephony.SmsManager
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import org.robolectric.Robolectric
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowContentResolver
import org.robolectric.shadows.ShadowSmsManager
import java.io.File

/** Enough of Android's SMS/MMS database, over SQLite, to record, read and delete messages in tests. */
class FakeTelephony : ContentProvider() {
    private val db by lazy {
        SQLiteDatabase.create(null).apply {
            execSQL(
                "CREATE TABLE sms (_id INTEGER PRIMARY KEY, thread_id INTEGER, address, body, date, date_sent, read, seen, type, status, sub_id)",
            )
            execSQL(
                "CREATE TABLE pdu (_id INTEGER PRIMARY KEY, thread_id INTEGER, date, date_sent, msg_box, read, seen, m_type, v, ct_t, " +
                    "m_cls, text_only, sub, sub_cs, sub_id)",
            )
            execSQL("CREATE TABLE part (_id INTEGER PRIMARY KEY, mid INTEGER, seq DEFAULT 0, ct, name, fn, chset, cid, cl, text)")
            execSQL("CREATE TABLE addr (_id INTEGER PRIMARY KEY, msg_id INTEGER, address, type, charset)")
            execSQL("CREATE TABLE threads (_id INTEGER PRIMARY KEY, recipient_ids UNIQUE)")
        }
    }

    private fun file(part: Long) = File(context!!.cacheDir, "part-$part")

    /** The table and row condition behind [uri]. */
    private fun target(uri: Uri): Pair<String, String> {
        val path = uri.pathSegments
        val id = path.firstOrNull()?.toLongOrNull()
        return when {
            uri.authority == "sms" -> "sms" to (id?.let { "_id = $it" } ?: "1")
            path.firstOrNull() == "part" -> "part" to (path.getOrNull(1)?.let { "_id = $it" } ?: "1")
            path.getOrNull(1) == "part" -> "part" to "mid = $id"
            path.getOrNull(1) == "addr" -> "addr" to "msg_id = $id"
            else -> "pdu" to (id?.let { "_id = $it" } ?: "1")
        }
    }

    override fun onCreate() = true

    override fun query(
        uri: Uri,
        projection: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        sortOrder: String?,
    ): Cursor {
        if (uri.lastPathSegment == "threadID") {
            val key = uri.getQueryParameters("recipient").sorted().joinToString(" ")
            db.execSQL("INSERT OR IGNORE INTO threads (recipient_ids) VALUES (?)", arrayOf(key))
            return db.rawQuery("SELECT _id FROM threads WHERE recipient_ids = ?", arrayOf(key))
        }
        val (table, row) = target(uri)
        return db.query(
            table,
            projection,
            listOfNotNull(row, selection).joinToString(" AND ") { "($it)" },
            selectionArgs,
            null,
            null,
            sortOrder,
        )
    }

    override fun insert(
        uri: Uri,
        values: ContentValues?,
    ): Uri? {
        val (table, _) = target(uri)
        if (table == refuse) return null
        val id = db.insertOrThrow(table, null, values)
        return when (table) {
            "part" -> "content://mms/part/$id".toUri().also { file(id).writeBytes(ByteArray(0)) }
            else -> ContentUris.withAppendedId("content://${uri.authority}".toUri(), id)
        }
    }

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<String>?,
    ): Int =
        target(uri).let { (table, row) ->
            db.update(table, values, listOfNotNull(row, selection).joinToString(" AND "), selectionArgs)
        }

    override fun delete(
        uri: Uri,
        selection: String?,
        selectionArgs: Array<String>?,
    ): Int = target(uri).let { (table, row) -> db.delete(table, listOfNotNull(row, selection).joinToString(" AND "), selectionArgs) }

    override fun openFile(
        uri: Uri,
        mode: String,
    ): ParcelFileDescriptor = ParcelFileDescriptor.open(file(ContentUris.parseId(uri)), ParcelFileDescriptor.parseMode(mode))

    override fun getType(uri: Uri): String? = null

    companion object {
        /** A table that takes no new rows. */
        var refuse: String? = null

        /** Installs one database behind Android's three message authorities. */
        fun install() {
            refuse = null
            // FileProvider remembers the previous test's folders.
            val roots = FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }
            (roots.get(null) as MutableMap<*, *>).clear()
            val info = ProviderInfo().apply { authority = "sms;mms;mms-sms" }
            val provider = Robolectric.buildContentProvider(FakeTelephony::class.java).create(info).get()
            listOf("sms", "mms", "mms-sms").forEach {
                ShadowContentResolver.registerProviderInternal(it, provider)
            }
        }
    }
}

/** A phone whose SmsManager throws on use, as it does without permission or a modem. */
class NoSending(
    base: Context,
) : ContextWrapper(base) {
    override fun getSystemService(name: String): Any? {
        if (name == getSystemServiceName(SmsManager::class.java)) throw SecurityException("No sending")
        return super.getSystemService(name)
    }
}

internal fun Application.outgoing(): List<Pair<String, Int>> =
    contentResolver
        .query(Telephony.Sms.CONTENT_URI, arrayOf(Telephony.Sms.BODY, Telephony.Sms.TYPE), null, null, "_id")!!
        .use { c -> buildList { while (c.moveToNext()) add(c.getString(0) to c.getInt(1)) } }

/** Splits texts itself: Robolectric leaves that to a telephony service it doesn't have. Nothing is sent. */
@Implements(SmsManager::class)
class SplittingSmsManager : ShadowSmsManager() {
    @Implementation
    fun divideMessage(text: String): ArrayList<String> = ArrayList(text.chunked(153))
}
