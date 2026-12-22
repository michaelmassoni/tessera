package io.github.michaelmassoni.tessera.core.dav.testing

import android.content.ContentProvider
import android.content.ContentProviderOperation
import android.content.ContentProviderResult
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri

/** One of [FakeProvider]'s tables, reached at `content://authority/<path>`. */
class FakeTable(
    val path: String,
    val numbers: List<String>,
    val texts: List<String>,
)

/**
 * A stand-in for the system's calendar or contacts database: the tables sync uses, in SQLite, with
 * batches applied as one transaction. It has none of the real provider's triggers or rules.
 */
open class FakeProvider(
    private val tables: List<FakeTable>,
) : ContentProvider() {
    val db: SQLiteDatabase = SQLiteDatabase.create(null)

    /** Throws to interrupt a write, as if the app were killed there. */
    var beforeInsert: (table: String, values: ContentValues) -> Unit = { _, _ -> }

    init {
        for (t in tables) {
            val columns = t.numbers.map { "$it INTEGER" } + t.texts.map { "$it TEXT" }
            db.execSQL("CREATE TABLE ${t.path} (_id INTEGER PRIMARY KEY AUTOINCREMENT, ${columns.joinToString()})")
        }
    }

    override fun onCreate() = true

    private fun table(uri: Uri) = tables.first { it.path == uri.pathSegments.first() }.path

    private fun where(
        uri: Uri,
        selection: String?,
    ): String? {
        val id = uri.pathSegments.getOrNull(1) ?: return selection
        return listOfNotNull("_id = $id", selection).joinToString(" AND ")
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor = db.query(table(uri), projection, where(uri, selection), selectionArgs, null, null, sortOrder)

    override fun insert(
        uri: Uri,
        values: ContentValues?,
    ): Uri {
        val row = values ?: ContentValues()
        beforeInsert(table(uri), row)
        return ContentUris.withAppendedId(uri, db.insertOrThrow(table(uri), "_id", row))
    }

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = db.update(table(uri), values, where(uri, selection), selectionArgs)

    override fun delete(
        uri: Uri,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = db.delete(table(uri), where(uri, selection), selectionArgs)

    override fun applyBatch(operations: ArrayList<ContentProviderOperation>): Array<ContentProviderResult> {
        db.beginTransaction()
        try {
            return super.applyBatch(operations).also { db.setTransactionSuccessful() }
        } finally {
            db.endTransaction()
        }
    }

    override fun getType(uri: Uri): String? = null

    /** The rows of [table] as text, by column. */
    fun rows(
        table: String,
        where: String? = null,
    ): List<Map<String, String?>> =
        db.query(table, null, where, null, null, null, "_id").use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        c.columnNames.indices.associate {
                            c.getColumnName(it) to
                                if (c.getType(it) == Cursor.FIELD_TYPE_BLOB) "(blob)" else c.getString(it)
                        },
                    )
                }
            }
        }

    companion object {
        /** Registers [provider] as [authority] for the test. Needs Robolectric. */
        fun <T : FakeProvider> register(
            context: Context,
            authority: String,
            provider: T,
        ): T {
            provider.attachInfo(
                context,
                android.content.pm.ProviderInfo().apply {
                    this.authority = authority
                    exported = true
                },
            )
            org.robolectric.shadows.ShadowContentResolver
                .registerProviderInternal(authority, provider)
            return provider
        }
    }
}
