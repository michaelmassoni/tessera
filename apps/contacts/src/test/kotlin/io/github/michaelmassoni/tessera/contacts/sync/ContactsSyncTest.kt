package io.github.michaelmassoni.tessera.contacts.sync

import android.accounts.Account
import android.accounts.AccountManager
import android.content.ContentValues
import android.content.Context
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.GroupMembership
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.Photo
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.Groups
import android.provider.ContactsContract.RawContacts
import androidx.core.content.edit
import io.github.michaelmassoni.tessera.contacts.engine.CardMapping
import io.github.michaelmassoni.tessera.core.dav.DavKind
import io.github.michaelmassoni.tessera.core.dav.ICal
import io.github.michaelmassoni.tessera.core.dav.SyncException
import io.github.michaelmassoni.tessera.core.dav.SyncProblem
import io.github.michaelmassoni.tessera.core.dav.testing.FakeDav
import io.github.michaelmassoni.tessera.core.dav.testing.FakeProvider
import io.github.michaelmassoni.tessera.core.dav.testing.FakeTable
import io.github.michaelmassoni.tessera.core.dav.testing.RealServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Base64
import kotlin.concurrent.thread

/** Contacts sync against a pretend server and contacts database. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ContactsSyncTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val account = Account("Contacts (tester@localhost)", ContactsAccounts.ACCOUNT_TYPE)
    private val server = FakeDav(DavKind.CardDav)
    private lateinit var provider: ContactsProvider

    /**
     * Stores a photo as ContactsProvider2 does: by itself, some time after it was written, as an
     * ordinary change that marks the contact. The thumbnail is just some bytes made from it.
     */
    private class ContactsProvider(
        private val photo: File,
    ) : FakeProvider(TABLES) {
        var photoDelayMs = 100L

        /** Something the person does while the photo is being stored. */
        var meanwhile: () -> Unit = {}
        var storing: Thread? = null

        /** As the real one, hides the rows of deleted contacts. */
        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor {
            val hidden =
                "raw_contact_id NOT IN (SELECT _id FROM raw_contacts WHERE deleted = 1)".takeIf {
                    uri.pathSegments.first() ==
                        "data"
                }
            return super.query(
                uri,
                projection,
                listOfNotNull(selection, hidden).joinToString(" AND ").ifEmpty { null },
                selectionArgs,
                sortOrder,
            )
        }

        override fun openAssetFile(
            uri: Uri,
            mode: String,
        ): AssetFileDescriptor {
            if (mode != "r") {
                val raw = uri.pathSegments[1]
                storing =
                    thread {
                        Thread.sleep(photoDelayMs)
                        meanwhile()
                        val thumbnail = byteArrayOf(photo.length().toByte(), 1, 2)
                        db.beginTransaction()
                        db.execSQL(
                            "INSERT INTO data (raw_contact_id, mimetype, data15) VALUES (?, ?, ?)",
                            arrayOf(raw, Photo.CONTENT_ITEM_TYPE, thumbnail),
                        )
                        db.execSQL("UPDATE raw_contacts SET dirty = 1, version = version + 1 WHERE _id = ?", arrayOf(raw))
                        db.setTransactionSuccessful()
                        db.endTransaction()
                    }
            }
            // Read back scaled down, so not the bytes that came.
            val file = if (mode == "r") File(photo.path + ".scaled").apply { writeText("scaled") } else photo
            val modes = ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_CREATE
            return AssetFileDescriptor(ParcelFileDescriptor.open(file, modes), 0, AssetFileDescriptor.UNKNOWN_LENGTH)
        }
    }

    private val photo by lazy { File(context.cacheDir, "photo") }

    @Before
    fun setUp() {
        provider = FakeProvider.register(context, ContactsContract.AUTHORITY, ContactsProvider(photo))
        AccountManager.get(context).addAccountExplicitly(account, null, Bundle().apply { putString("href", server.collection) })
    }

    @After
    fun tearDown() = server.close()

    private fun sync(method: GroupMethod = GroupMethod.SeparateVCards) =
        ContactsSync(context, account, server.client(), method, PHOTO_WAIT_MS).sync()

    private fun assertRefused(block: () -> Unit = { sync() }) =
        assertEquals(SyncProblem.Other, assertThrows(SyncException::class.java) { block() }.problem)

    private fun card(
        uid: String,
        name: String,
        extra: String = "",
    ) = "BEGIN:VCARD\r\nVERSION:3.0\r\nUID:$uid\r\nFN:$name\r\nN:;$name;;;\r\nTEL;TYPE=CELL:0412 345 678\r\n${extra}END:VCARD\r\n"

    private fun group(
        name: String,
        vararg members: String,
    ) = "BEGIN:VCARD\r\nVERSION:3.0\r\nUID:$name\r\nFN:$name\r\nX-ADDRESSBOOKSERVER-KIND:group\r\n" +
        members.joinToString("") { "X-ADDRESSBOOKSERVER-MEMBER:urn:uuid:$it\r\n" } + "END:VCARD\r\n"

    private fun raws(where: String? = null) = provider.rows("raw_contacts", where)

    private fun raw(uid: String) = raws("sync2 = '$uid'").single()

    private fun data(mime: String) = provider.rows("data", "mimetype = '$mime'")

    private fun names() = data(StructuredName.CONTENT_ITEM_TYPE).map { it[Data.DATA1] }.toSet()

    private fun rename(
        uid: String,
        name: String,
    ) {
        val id = raw(uid)["_id"]
        provider.db.execSQL("UPDATE data SET data1 = '$name', data2 = '$name' WHERE raw_contact_id = $id AND mimetype LIKE '%/name'")
        provider.db.execSQL("UPDATE raw_contacts SET dirty = 1, version = version + 1 WHERE _id = $id")
    }

    private fun delete(uid: String) = provider.db.execSQL("UPDATE raw_contacts SET deleted = 1, dirty = 1 WHERE sync2 = '$uid'")

    private fun members(title: String): Set<String?> {
        val group = provider.rows("groups", "title = '$title'").single()["_id"]
        return data(GroupMembership.CONTENT_ITEM_TYPE)
            .filter { it[Data.DATA1] == group }
            .map { m -> raws("_id = ${m[Data.RAW_CONTACT_ID]}").single()[RawContacts.SYNC2] }
            .toSet()
    }

    private fun addGroup(title: String) =
        provider.insert(
            Groups.CONTENT_URI,
            ContentValues().apply {
                put(Groups.ACCOUNT_NAME, account.name)
                put(Groups.ACCOUNT_TYPE, account.type)
                put(Groups.TITLE, title)
                put(Groups.DIRTY, 1)
            },
        )

    @Test
    fun `contacts, photos and groups come down, and changes go up`() {
        server.store("a.vcf", card("a", "Ada", extra = "PHOTO;ENCODING=b;TYPE=PNG:$PNG\r\n"))
        server.store("b.vcf", card("b", "Bob"))
        server.store("g.vcf", group("Friends", "a", "b"))
        sync()
        assertEquals(setOf("Ada", "Bob"), names())
        assertEquals(PNG, Base64.getEncoder().encodeToString(photo.readBytes()))
        assertEquals(setOf("a", "b"), members("Friends"))
        assertEquals(server.token, ContactsAccounts.token(context, account))
        rename("a", "Ada L")
        sync()
        assertTrue(
            server.resources
                .getValue("a.vcf")
                .text
                .contains("FN:Ada L"),
        )
        assertTrue(
            server.resources
                .getValue("a.vcf")
                .text
                .contains("PHOTO"),
        )
        assertEquals(1, server.requests("PUT").size)
    }

    @Test
    fun `contacts go both ways with a real server`() =
        RealServer.each { real ->
            real.withAddressBook { book ->
                val client = real.client

                fun sync() = ContactsSync(context, account, client, GroupMethod.SeparateVCards, PHOTO_WAIT_MS).sync()

                fun etags() = client.etags(book, DavKind.CardDav).map { it.etag }.toSet()

                fun texts() = client.fetch(book, client.etags(book, DavKind.CardDav).map { it.href }, DavKind.CardDav).map { it.data!! }
                for (table in listOf("data", "raw_contacts", "groups")) provider.db.execSQL("DELETE FROM $table")
                AccountManager.get(context).setUserData(account, "href", book)
                ContactsAccounts.setToken(context, account, null)
                val cards =
                    mapOf(
                        "a" to card("a", "Ada", extra = "PHOTO;ENCODING=b;TYPE=PNG:$PNG\r\nX-OTHER:kept\r\n"),
                        "b" to card("b", "Bob"),
                        "g" to group("Friends", "a", "b").replace("FN:Friends", "FN:Friends\r\nN:Friends;;;;"),
                    )
                for ((name, text) in cards) assertEquals(201, client.put("$book$name.vcf", text, null, DavKind.CardDav).code)
                sync()
                assertEquals(setOf("Ada", "Bob"), names())
                assertEquals(setOf("a", "b"), members("Friends"))

                rename("a", "Ada L")
                addGroup("Work")
                sync()
                assertEquals(4, texts().size)
                assertTrue(texts().any { "FN:Ada L" in it && "PHOTO" in it && "X-OTHER:kept" in it })
                assertTrue(texts().any { "FN:Work" in it })
                val before = etags()
                sync()
                assertEquals("nothing changed", before, etags())

                delete("b")
                client.delete("${book}a.vcf", null)
                sync()
                assertTrue(raws().isEmpty())
                assertTrue(texts().none { "FN:Ada" in it || "FN:Bob" in it })
            }
        }

    private val withPhoto get() = card("a", "Ada", extra = "PHOTO;ENCODING=b;TYPE=PNG:$PNG\r\n")

    @Test
    fun `a downloaded photo isn't sent back`() {
        server.store("a.vcf", withPhoto)
        sync()
        provider.storing?.join()
        assertEquals("0", raw("a")[RawContacts.DIRTY])
        sync()
        // Nor when it replaces one, nor when the provider takes longer than the sync waits.
        server.store("a.vcf", withPhoto.replace("Ada", "Ada L"))
        sync()
        sync()
        provider.photoDelayMs = PHOTO_WAIT_MS + 1_000
        server.store("a.vcf", withPhoto.replace("Ada", "Ada M"))
        sync()
        provider.storing?.join()
        assertEquals("1", raw("a")[RawContacts.DIRTY])
        sync()
        assertEquals("0", raw("a")[RawContacts.DIRTY])
        sync()
        assertEquals(emptyList<String>(), server.requests("PUT"))
        assertEquals(1, data(Photo.CONTENT_ITEM_TYPE).size)
    }

    @Test
    fun `an edit made while the photo is stored is sent, without the photo`() {
        for (delay in listOf(100, PHOTO_WAIT_MS + 1_000)) {
            server.store("a.vcf", withPhoto)
            provider.photoDelayMs = delay
            provider.meanwhile = { rename("a", "Mine") }
            sync()
            provider.storing?.join()
            assertEquals("1", raw("a")[RawContacts.DIRTY])
            server.requests.clear()
            sync()
            assertEquals(listOf("PUT a.vcf"), server.requests("PUT"))
            val text = server.resources.getValue("a.vcf").text
            assertTrue(text, text.contains("FN:Mine"))
            assertTrue(text, ICal.unfold(text).any { it.endsWith(PNG) })
            assertEquals("0", raw("a")[RawContacts.DIRTY])
        }
    }

    @Test
    fun `a photo that isn't a picture holds nothing up`() {
        server.store("a.vcf", card("a", "Ada", extra = "PHOTO;ENCODING=b;TYPE=JPEG:aGVsbG8=\r\n"))
        sync()
        assertEquals(null, provider.storing)
        rename("a", "Ada L")
        sync()
        assertTrue(
            server.resources
                .getValue("a.vcf")
                .text
                .contains("aGVsbG8="),
        )
    }

    @Test
    fun `a deletion the server can't do now is tried again`() {
        server.store("a.vcf", card("a", "Ada"))
        server.store("g.vcf", group("Friends", "a"))
        sync()
        delete("a")
        provider.db.execSQL("UPDATE groups SET deleted = 1, dirty = 1")
        server.refuse = { method, _ -> 503.takeIf { method == "DELETE" } }
        assertRefused()
        assertEquals("1", raw("a")[RawContacts.DELETED])
        assertEquals("1", provider.rows("groups").single()[Groups.DELETED])
        server.refuse = { _, _ -> null }
        sync()
        assertTrue(server.resources.isEmpty())
        assertTrue(raws().isEmpty())
        assertTrue(provider.rows("groups").isEmpty())
    }

    @Test
    fun `a deletion the server forbids brings the contact and the group back`() {
        server.store("a.vcf", card("a", "Ada"))
        server.store("g.vcf", group("Friends", "a"))
        sync()
        delete("a")
        provider.db.execSQL("UPDATE groups SET deleted = 1, dirty = 1")
        provider.db.execSQL("DELETE FROM data WHERE mimetype LIKE '%/group_membership'")
        server.refuse = { method, _ -> 403.takeIf { method == "DELETE" } }
        assertRefused()
        assertEquals("0", raw("a")[RawContacts.DELETED])
        assertEquals("0", raw("a")[RawContacts.DIRTY])
        assertEquals("0", provider.rows("groups").single()[Groups.DELETED])
        assertEquals(setOf("a"), members("Friends"))
        sync()
        assertEquals(0, server.requests("PUT").size)
    }

    @Test
    fun `one refused contact or group doesn't hold up the others, and stays to be sent`() {
        server.store("a.vcf", card("a", "Ada"))
        server.store("b.vcf", card("b", "Bob"))
        sync()
        rename("a", "Ada L")
        rename("b", "Bobby")
        addGroup("Refused")
        server.store("c.vcf", card("c", "Cy"))
        server.refuse = { method, name -> 403.takeIf { method == "PUT" && name != "b.vcf" } }
        assertRefused()
        assertEquals(setOf("Ada L", "Bobby", "Cy"), names())
        assertEquals("1", raw("a")[RawContacts.DIRTY])
        assertTrue(
            server.resources
                .getValue("b.vcf")
                .text
                .contains("FN:Bobby"),
        )
        server.refuse = { _, _ -> null }
        sync()
        assertTrue(
            server.resources
                .getValue("a.vcf")
                .text
                .contains("FN:Ada L"),
        )
        assertTrue(server.resources.values.any { it.text.contains("FN:Refused") })
    }

    @Test
    fun `a refused edit isn't lost when the server's copy changes meanwhile`() {
        server.store("a.vcf", card("a", "Ada"))
        sync()
        rename("a", "Mine")
        server.store("a.vcf", card("a", "Theirs"))
        server.refuse = { method, _ -> 500.takeIf { method == "PUT" } }
        assertRefused()
        assertEquals(setOf("Mine"), names())
        // Both changed it: the server's version wins, as docs/sync.md says.
        server.refuse = { _, _ -> null }
        sync()
        assertEquals(setOf("Theirs"), names())
        assertEquals("0", raw("a")[RawContacts.DIRTY])
    }

    @Test
    fun `a contact changed on the server stays in its groups`() {
        server.store("a.vcf", card("a", "Ada"))
        server.store("g.vcf", group("Friends", "a"))
        sync()
        server.store("a.vcf", card("a", "Ada L"))
        sync()
        assertEquals(setOf("a"), members("Friends"))
        sync()
        assertEquals(0, server.requests("PUT").size)
    }

    @Test
    fun `an interrupted sync leaves no half-written contact`() {
        server.store("a.vcf", card("a", "Ada"))
        provider.beforeInsert = { _, values -> check(values.getAsString(Data.MIMETYPE) != Phone.CONTENT_ITEM_TYPE) }
        assertThrows(IllegalStateException::class.java) { sync() }
        assertTrue(raws().isEmpty())
        provider.beforeInsert = { _, _ -> }
        sync()
        assertEquals(setOf("Ada"), names())
        // The same for an update: the contact as it was, until the next sync.
        server.store("a.vcf", card("a", "Ada L"))
        provider.beforeInsert = { _, values -> check(values.getAsString(Data.MIMETYPE) != Phone.CONTENT_ITEM_TYPE) }
        assertThrows(IllegalStateException::class.java) { sync() }
        assertEquals(setOf("Ada"), names())
        assertEquals(1, data(Phone.CONTENT_ITEM_TYPE).size)
        provider.beforeInsert = { _, _ -> }
        sync()
        assertEquals(setOf("Ada L"), names())
        assertEquals(1, raws().size)
    }

    @Test
    fun `an interrupted sync doesn't take a group's members off the server`() {
        server.store("a.vcf", card("a", "Ada"))
        server.store("g.vcf", group("Friends", "a"))
        provider.beforeInsert = { _, values -> check(values.getAsString(Data.MIMETYPE) != GroupMembership.CONTENT_ITEM_TYPE) }
        assertThrows(IllegalStateException::class.java) { sync() }
        provider.beforeInsert = { _, _ -> }
        sync()
        assertEquals(setOf("a"), members("Friends"))
        assertTrue(
            server.resources
                .getValue("g.vcf")
                .text
                .contains("urn:uuid:a"),
        )
    }

    @Test
    fun `categories become groups`() {
        server.store("a.vcf", card("a", "Ada", extra = "CATEGORIES:Friends,Work\r\n"))
        sync(GroupMethod.Categories)
        assertEquals(setOf("a"), members("Friends"))
        assertEquals(setOf("a"), members("Work"))
        server.store("a.vcf", card("a", "Ada", extra = "CATEGORIES:Work\r\n"))
        sync(GroupMethod.Categories)
        assertEquals(emptySet<String>(), members("Friends"))
        assertEquals(setOf("a"), members("Work"))
    }

    @Test
    fun `a contact the server sent no data for comes with the next sync`() {
        server.store("a.vcf", card("a", "Ada"))
        server.store("b.vcf", card("b", "Bob"))
        server.store("g.vcf", group("Friends", "a", "b"))
        server.withoutData += "a.vcf"
        sync()
        assertEquals(setOf("Bob"), names())
        server.withoutData.clear()
        sync()
        assertEquals(setOf("Ada", "Bob"), names())
        assertEquals("in its group too", setOf("a", "b"), members("Friends"))
        assertTrue(
            server.resources
                .getValue("g.vcf")
                .text
                .contains("urn:uuid:a"),
        )
        assertEquals(server.token, ContactsAccounts.token(context, account))
    }

    @Test
    fun `an expired token compares everything, deletions included`() {
        server.store("a.vcf", card("a", "Ada"))
        server.store("b.vcf", card("b", "Bob"))
        server.store("c.vcf", card("c", "Cy"))
        sync()
        server.remove("a.vcf")
        server.oldestToken = 4
        sync()
        assertEquals(2, raws().size)
        server.remove("b.vcf")
        sync()
        assertEquals("c", raws().single()[RawContacts.SYNC2])
        assertEquals(server.token, ContactsAccounts.token(context, account))
    }

    private fun requestsSince(block: () -> Unit): List<String> {
        server.requests.clear()
        block()
        return server.requests("PUT")
    }

    @Test
    fun `a group keeps the members this phone doesn't have`() {
        server.store("a.vcf", card("a", "Ada"))
        server.store("g.vcf", group("Friends", "a", "elsewhere").replace("END:", "X-ADDRESSBOOKSERVER-MEMBER:mailto:x@example.org\r\nEND:"))
        sync()
        assertEquals(emptyList<String>(), requestsSince { sync() })
        provider.db.execSQL("UPDATE groups SET title = 'Pals', dirty = 1")
        sync()
        val text = server.resources.getValue("g.vcf").text
        assertTrue(text, text.contains("FN:Pals"))
        assertTrue(text, text.contains("MEMBER:urn:uuid:a\r\n"))
        assertTrue(text, text.contains("MEMBER:urn:uuid:elsewhere\r\n"))
        assertTrue(text, text.contains("MEMBER:mailto:x@example.org\r\n"))
        assertEquals(emptyList<String>(), requestsSince { sync() })
    }

    @Test
    fun `a contact that arrives after its group joins it`() {
        server.store("g.vcf", group("Friends", "late"))
        sync()
        server.store("late.vcf", card("late", "Lee"))
        sync()
        assertEquals(setOf("late"), members("Friends"))
        assertEquals(emptyList<String>(), requestsSince { sync() })
        assertTrue(
            server.resources
                .getValue("g.vcf")
                .text
                .contains("urn:uuid:late"),
        )
    }

    @Test
    fun `a contact taken out of a group or deleted here leaves it on the server`() {
        for (uid in listOf("a", "b", "c")) server.store("$uid.vcf", card(uid, uid))
        server.store("g.vcf", group("Friends", "a", "b", "c"))
        sync()
        val id = raw("a")["_id"]
        provider.db.execSQL("DELETE FROM data WHERE raw_contact_id = $id AND mimetype LIKE '%/group_membership'")
        delete("b")
        sync()
        assertEquals(listOf("c"), CardMapping.readGroup(CardMapping.parse(server.resources.getValue("g.vcf").text)!!)!!.members)
    }

    @Test
    fun `a group keeps a contact whose deletion was refused`() {
        for (status in listOf(403, 503)) {
            server.store("a.vcf", card("a", "Ada"))
            server.store("g.vcf", group("Friends", "a"))
            sync()
            delete("a")
            server.refuse = { method, _ -> status.takeIf { method == "DELETE" } }
            assertEquals(emptyList<String>(), requestsSince { assertRefused() })
            server.refuse = { _, _ -> null }
        }
    }

    @Test
    fun `categories method, a deleted group leaves its members' cards`() {
        server.store("a.vcf", card("a", "Ada", extra = "CATEGORIES:Friends,Work\r\n"))
        server.store("b.vcf", card("b", "Bob", extra = "CATEGORIES:Work\r\n"))
        sync(GroupMethod.Categories)
        // Renamed first, so its cards know it by the old name. The provider drops the memberships itself.
        val id = provider.rows("groups", "title = 'Friends'").single()["_id"]
        provider.db.execSQL("UPDATE groups SET title = 'Pals', deleted = 1, dirty = 1 WHERE _id = $id")
        provider.db.execSQL("DELETE FROM data WHERE mimetype LIKE '%/group_membership' AND data1 = '$id'")
        assertEquals(listOf("PUT a.vcf"), requestsSince { sync(GroupMethod.Categories) })
        val text = server.resources.getValue("a.vcf").text
        assertTrue(text, text.contains("CATEGORIES:Work\r\n"))
        assertEquals(1, provider.rows("groups").size)
    }

    @Test
    fun `a change of group method waits while an edit is refused`() {
        server.store("a.vcf", card("a", "Ada"))
        sync()
        rename("a", "Ada L")
        context
            .getSharedPreferences(
                "contacts_sync",
                Context.MODE_PRIVATE,
            ).edit(commit = true) { putString("group_method_next", "Categories") }
        server.refuse = { method, _ -> 403.takeIf { method == "PUT" } }
        assertRefused { ContactsSyncWorker.syncAll(context, server.client()) }
        assertEquals(setOf("Ada L"), names())
        assertEquals(GroupMethod.SeparateVCards, ContactsAccounts.groupMethod(context))
        server.refuse = { _, _ -> null }
        ContactsSyncWorker.syncAll(context, server.client())
        assertEquals(GroupMethod.Categories, ContactsAccounts.groupMethod(context))
        assertTrue(
            server.resources
                .getValue("a.vcf")
                .text
                .contains("FN:Ada L"),
        )
        assertEquals("a", raws().single()[RawContacts.SYNC2])
    }

    @Test
    fun `a refused password stops at once`() {
        server.store("a.vcf", card("a", "Ada"))
        server.store("b.vcf", card("b", "Bob"))
        sync()
        rename("a", "Ada L")
        rename("b", "Bobby")
        server.requests.clear()
        server.refuse = { _, _ -> 401 }
        assertEquals(SyncProblem.WrongLogin, assertThrows(SyncException::class.java) { sync() }.problem)
        assertEquals(1, server.requests.size)
        assertEquals(2, raws("dirty = 1").size)
    }

    private companion object {
        const val PHOTO_WAIT_MS = 2_000L

        /** One pixel. */
        const val PNG = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg=="
        val SYNCED = listOf("sourceid", "sync1", "sync2", "sync3", "account_name", "account_type")
        val TABLES =
            listOf(
                FakeTable("raw_contacts", listOf("deleted INTEGER DEFAULT 0, version INTEGER DEFAULT 1, dirty"), SYNCED),
                FakeTable("groups", listOf("deleted INTEGER DEFAULT 0, group_visible INTEGER, dirty"), SYNCED + "title"),
                FakeTable("data", listOf("raw_contact_id"), listOf("mimetype") + (1..15).map { "data$it" }),
            )
    }
}
