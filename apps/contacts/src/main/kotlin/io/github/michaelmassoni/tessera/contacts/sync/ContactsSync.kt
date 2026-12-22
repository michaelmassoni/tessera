package io.github.michaelmassoni.tessera.contacts.sync

import android.accounts.Account
import android.content.ContentProviderOperation
import android.content.ContentProviderResult
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.OperationApplicationException
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.RemoteException
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.CommonDataKinds.GroupMembership
import android.provider.ContactsContract.CommonDataKinds.Nickname
import android.provider.ContactsContract.CommonDataKinds.Note
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.Photo
import android.provider.ContactsContract.CommonDataKinds.Relation
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import android.provider.ContactsContract.CommonDataKinds.Website
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.Groups
import android.provider.ContactsContract.RawContacts
import io.github.michaelmassoni.tessera.contacts.engine.CardContact
import io.github.michaelmassoni.tessera.contacts.engine.CardGroup
import io.github.michaelmassoni.tessera.contacts.engine.CardMapping
import io.github.michaelmassoni.tessera.contacts.engine.CardTypes
import io.github.michaelmassoni.tessera.contacts.engine.PostalAddress
import io.github.michaelmassoni.tessera.contacts.engine.Typed
import io.github.michaelmassoni.tessera.core.dav.Component
import io.github.michaelmassoni.tessera.core.dav.Dav
import io.github.michaelmassoni.tessera.core.dav.DavClient
import io.github.michaelmassoni.tessera.core.dav.DavKind
import io.github.michaelmassoni.tessera.core.dav.ICal
import io.github.michaelmassoni.tessera.core.dav.SyncException
import io.github.michaelmassoni.tessera.core.dav.SyncProblem
import io.github.michaelmassoni.tessera.core.dav.SyncProblems
import io.github.michaelmassoni.tessera.core.dav.isDeleted
import io.github.michaelmassoni.tessera.core.dav.isSuccess
import io.github.michaelmassoni.tessera.core.dav.stopsSync
import io.github.michaelmassoni.tessera.core.settings.DataFile
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.UUID

/**
 * Syncs one address book (one Android account) with the server: local changes go up first
 * (contacts, then groups), then the server's changes come down. On a conflict the server wins.
 * What the server refuses stays here, still to be sent, while the rest syncs; the sync then ends with
 * that problem.
 *
 * A raw contact's resource name is its SOURCE_ID, its ETag SYNC1, its vCard UID SYNC2 and a hash
 * of its photo as last synced SYNC3. The server's last text of each resource is kept in the app's
 * own storage (vCards with photos are too big for a column), so writing back changes only what
 * changed. Groups: SOURCE_ID, SYNC1 and SYNC2 the same, for the "separate vCards" method.
 */
class ContactsSync(
    private val context: Context,
    private val account: Account,
    private val client: DavClient,
    private val method: GroupMethod,
    private val photoWaitMs: Long = 10_000,
) {
    private val resolver: ContentResolver = context.contentResolver
    private val href = ContactsAccounts.href(context, account) ?: throw SyncException(SyncProblem.Other, "no address book")
    private val rawUri = ContactsAccounts.asSyncAdapter(RawContacts.CONTENT_URI, account)
    private val dataUri = ContactsAccounts.asSyncAdapter(Data.CONTENT_URI, account)
    private val groupsUri = ContactsAccounts.asSyncAdapter(Groups.CONTENT_URI, account)
    private val store = File(context.filesDir, "cards/" + hash(account.name.toByteArray()).take(16)).apply { mkdirs() }
    private val problems = SyncProblems()

    /** The UIDs of contacts deleted here, once they're gone from the server too: groups drop them. */
    private val deletedHere = mutableSetOf<String>()

    fun sync() {
        if (method == GroupMethod.Categories) markMembersOfChangedGroups()
        val refetch = uploadContacts()
        val refused = if (method == GroupMethod.SeparateVCards) uploadGroups(refetch) else emptySet()
        download(refetch, refused)
        problems.report()
    }

    /** Wipes this address book from the phone (to read it again, after a group method change). */
    fun wipe() {
        resolver.delete(rawUri, "${RawContacts.ACCOUNT_NAME} = ? AND ${RawContacts.ACCOUNT_TYPE} = ?", arrayOf(account.name, account.type))
        resolver.delete(groupsUri, "${Groups.ACCOUNT_NAME} = ? AND ${Groups.ACCOUNT_TYPE} = ?", arrayOf(account.name, account.type))
        store.listFiles()?.forEach { it.delete() }
        ContactsAccounts.setToken(context, account, null)
    }

    // ---- local rows ----

    private data class LocalRaw(
        val id: Long,
        val name: String?,
        val etag: String?,
        val uid: String?,
        val photoHash: String?,
        val dirty: Boolean,
        val deleted: Boolean,
    )

    private fun raws(
        selection: String? = null,
        args: Array<String>? = null,
    ): List<LocalRaw> {
        val out = mutableListOf<LocalRaw>()
        val where = listOfNotNull("${RawContacts.ACCOUNT_NAME} = ? AND ${RawContacts.ACCOUNT_TYPE} = ?", selection).joinToString(" AND ")
        resolver
            .query(
                rawUri,
                arrayOf(
                    RawContacts._ID,
                    RawContacts.SOURCE_ID,
                    RawContacts.SYNC1,
                    RawContacts.SYNC2,
                    RawContacts.SYNC3,
                    RawContacts.DIRTY,
                    RawContacts.DELETED,
                ),
                where,
                arrayOf(account.name, account.type) + args.orEmpty(),
                null,
            )?.use { c ->
                while (c.moveToNext()) {
                    out +=
                        LocalRaw(
                            c.getLong(0),
                            c.getString(1),
                            c.getString(2),
                            c.getString(3),
                            c.getString(4),
                            c.getInt(5) != 0,
                            c.getInt(6) != 0,
                        )
                }
            }
        return out
    }

    private data class LocalGroup(
        val id: Long,
        val name: String?,
        val etag: String?,
        val uid: String?,
        val title: String,
        val dirty: Boolean,
        val deleted: Boolean,
    )

    private fun groups(): List<LocalGroup> {
        val out = mutableListOf<LocalGroup>()
        resolver
            .query(
                groupsUri,
                arrayOf(Groups._ID, Groups.SOURCE_ID, Groups.SYNC1, Groups.SYNC2, Groups.TITLE, Groups.DIRTY, Groups.DELETED),
                "${Groups.ACCOUNT_NAME} = ? AND ${Groups.ACCOUNT_TYPE} = ?",
                arrayOf(account.name, account.type),
                null,
            )?.use { c ->
                while (c.moveToNext()) {
                    out +=
                        LocalGroup(
                            c.getLong(0),
                            c.getString(1),
                            c.getString(2),
                            c.getString(3),
                            c.getString(4).orEmpty(),
                            c.getInt(5) != 0,
                            c.getInt(6) != 0,
                        )
                }
            }
        return out
    }

    // ---- upload ----

    /** Categories method: a renamed or deleted group changes its members' vCards. */
    private fun markMembersOfChangedGroups() {
        val changed = groups().filter { it.dirty || it.deleted }
        if (changed.any { it.deleted }) markMembersOfDeletedGroups()
        for (g in changed) {
            members(g.id).forEach { raw -> setRaw(raw, ContentValues().apply { put(RawContacts.DIRTY, 1) }) }
            if (g.deleted) {
                resolver.delete(ContentUris.withAppendedId(groupsUri, g.id), null, null)
            } else {
                resolver.update(ContentUris.withAppendedId(groupsUri, g.id), ContentValues().apply { put(Groups.DIRTY, 0) }, null, null)
            }
        }
    }

    /**
     * Marks the contacts whose vCard names a group they're no longer in. The provider drops a deleted
     * group's memberships at once, without marking its contacts, so only their saved vCards tell.
     */
    private fun markMembersOfDeletedGroups() {
        for (raw in raws("${RawContacts.DELETED} = 0 AND ${RawContacts.DIRTY} = 0")) {
            val before = raw.name?.let(::saved)?.let(CardMapping::readContact) ?: continue
            val now = readContact(raw.id, before.uid).categories
            if (now.toSet() != before.categories.toSet()) setRaw(raw.id, ContentValues().apply { put(RawContacts.DIRTY, 1) })
        }
    }

    private fun uploadContacts(): MutableSet<String> {
        val refetch = mutableSetOf<String>()
        for (raw in raws("${RawContacts.DIRTY} = 1")) {
            problems.carryOn { if (raw.deleted) uploadDeletion(raw, refetch) else uploadContact(raw, refetch) }
        }
        return refetch
    }

    private fun uploadDeletion(
        raw: LocalRaw,
        refetch: MutableSet<String>,
    ) {
        if (raw.name != null && !deleteOnServer(raw.name, refetch)) return
        resolver.delete(ContentUris.withAppendedId(rawUri, raw.id), null, null)
        raw.name?.let { file(it).delete() }
        raw.uid?.let { deletedHere += it }
    }

    /**
     * Whether [name] is gone from the server. When it isn't the problem is noted, and one that's not
     * allowed to be deleted comes back ([refetch]); any other stays deleted here, to try again.
     */
    private fun deleteOnServer(
        name: String,
        refetch: MutableSet<String>,
    ): Boolean {
        val reply = client.delete(resource(name), null)
        if (reply.isDeleted) return true
        if (reply.code == 403) refetch += name
        problems.refused("DELETE", reply)
        return false
    }

    private fun uploadContact(
        raw: LocalRaw,
        refetch: MutableSet<String>,
    ) {
        val uid = raw.uid ?: UUID.randomUUID().toString()
        val name = raw.name ?: (URLEncoder.encode(uid, "UTF-8") + ".vcf")
        val previous = raw.name?.let(::saved)
        val contact = readContact(raw.id, uid)
        var text = CardMapping.writeContact(contact, previous)
        // The photo: sent again only when it changed here (the server's full-size one stays).
        val thumb = thumbnail(raw.id)
        val thumbHash = thumb?.let(::hash)
        // One that hadn't been stored yet when it was downloaded is the server's too, not a change.
        val downloaded = raw.photoHash == PHOTO_ON_ITS_WAY
        val photoHash = if (downloaded && thumb == null) PHOTO_ON_ITS_WAY else thumbHash
        if (downloaded && raw.etag != null && raw.name?.let(::saved)?.let(ICal::write) == text) {
            // Only the photo marked it changed.
            setRaw(
                raw.id,
                ContentValues().apply {
                    put(RawContacts.SYNC3, photoHash)
                    put(RawContacts.DIRTY, 0)
                },
            )
            return
        }
        if (thumbHash != raw.photoHash && !downloaded) text = CardMapping.withPhoto(text, thumb?.let { displayPhoto(raw.id) ?: it })
        val reply = client.put(resource(name), text, raw.name?.let { raw.etag }, DavKind.CardDav)
        when {
            reply.isSuccess -> {
                setRaw(
                    raw.id,
                    ContentValues().apply {
                        put(RawContacts.SOURCE_ID, name)
                        put(RawContacts.SYNC1, reply.etag)
                        put(RawContacts.SYNC2, uid)
                        put(RawContacts.SYNC3, photoHash)
                        put(RawContacts.DIRTY, 0)
                    },
                )
                keep(name, text)
                if (reply.etag == null) refetch += name
            }

            reply.code == 412 || (reply.code == 409 && raw.name != null) -> {
                refetch += name
            }

            // Refused (a read-only address book, something in the card it won't take, an error): the edit stays, to be sent again.
            else -> {
                problems.refused("PUT", reply)
            }
        }
    }

    /**
     * Separate-vCards method: groups renamed, made, deleted here, or whose members changed. Returns
     * those refused, still to be sent (a change of members doesn't mark the group itself).
     */
    private fun uploadGroups(refetch: MutableSet<String>): Set<String> {
        val refused = mutableSetOf<String>()
        // One whose deletion the server refused is still there, and still in its groups.
        val uids = raws().filter { !it.deleted }.associate { it.id to it.uid }
        for (g in groups()) {
            problems.carryOn {
                if (!g.deleted) {
                    uploadGroup(g, uids, refetch, refused)
                } else if (g.name == null || deleteOnServer(g.name, refetch)) {
                    resolver.delete(ContentUris.withAppendedId(groupsUri, g.id), null, null)
                    g.name?.let { file(it).delete() }
                }
            }
        }
        return refused
    }

    private fun uploadGroup(
        g: LocalGroup,
        uids: Map<Long, String?>,
        refetch: MutableSet<String>,
        refused: MutableSet<String>,
    ) {
        val previous = g.name?.let(::saved)
        val before = previous?.let(CardMapping::readGroup)
        // Who's in it here, and those it lists that this phone doesn't have (in another address book, say).
        val known = uids.values.filterNotNull().toSet() + deletedHere
        val elsewhere = before?.members.orEmpty().filter { it !in known }
        val members = (members(g.id).mapNotNull { uids[it] } + elsewhere).distinct().sorted()
        if (!g.dirty && before != null && before.name == g.title && before.members.sorted() == members) return
        val uid = g.uid ?: UUID.randomUUID().toString()
        val name = g.name ?: (URLEncoder.encode(uid, "UTF-8") + ".vcf")
        val text = CardMapping.writeGroup(CardGroup(uid, g.title, members), previous)
        val reply = client.put(resource(name), text, g.name?.let { g.etag }, DavKind.CardDav)
        if (reply.isSuccess) {
            resolver.update(
                ContentUris.withAppendedId(groupsUri, g.id),
                ContentValues().apply {
                    put(Groups.SOURCE_ID, name)
                    put(Groups.SYNC1, reply.etag)
                    put(Groups.SYNC2, uid)
                    put(Groups.DIRTY, 0)
                },
                null,
                null,
            )
            keep(name, text)
            if (reply.etag == null) refetch += name
        } else if (reply.code == 412 || (reply.code == 409 && g.name != null)) {
            refetch += name
        } else {
            refused += name
            problems.refused("PUT", reply)
        }
    }

    // ---- download ----

    private fun download(
        refetch: Set<String>,
        refusedGroups: Set<String>,
    ) {
        val localRaws = raws().filter { it.name != null }.associateBy { it.name!! }
        val localGroups = groups().filter { it.name != null }.associateBy { it.name!! }
        val etags = localRaws.mapValues { it.value.etag } + localGroups.mapValues { it.value.etag }
        // Still to be sent (refused, or edited just now): the server's copy doesn't replace these.
        val waiting = localRaws.filterValues { it.dirty }.keys + localGroups.filterValues { it.dirty }.keys + refusedGroups - refetch
        val changed = mutableSetOf<String>()
        val gone = mutableSetOf<String>()
        val token = ContactsAccounts.token(context, account)
        var newToken: String?
        val changes =
            try {
                client.changes(href, token)
            } catch (e: SyncException) {
                if (e.stopsSync) throw e
                null
            }
        if (changes != null) {
            for (r in changes.responses) {
                val name = nameOf(r.href)
                if (r.status == 404) {
                    gone += name
                } else if (etags[name] != r.etag || r.etag == null) {
                    changed += name
                }
            }
            // A first listing names everything there is, so what it doesn't name was deleted.
            if (token == null) gone += etags.keys - changes.responses.map { nameOf(it.href) }.toSet()
            newToken = changes.syncToken
        } else {
            val onServer = client.etags(href, DavKind.CardDav).associate { nameOf(it.href) to it.etag }
            onServer.forEach { (name, etag) -> if (etags[name] != etag || etag == null) changed += name }
            gone += etags.keys - onServer.keys
            newToken = null
        }
        changed += refetch
        changed -= gone
        changed -= waiting
        gone -= waiting

        // A contact that arrives after its groups joins them.
        val groupsOf = mutableMapOf<String, MutableSet<Long>>()
        if (method == GroupMethod.SeparateVCards) {
            for (g in localGroups.values.filter { !it.deleted }) {
                saved(g.name!!)?.let(CardMapping::readGroup)?.members?.forEach { groupsOf.getOrPut(it) { mutableSetOf() } += g.id }
            }
        }
        val missing = changed.toMutableSet()
        val groupsDownloaded = mutableListOf<DownloadedGroup>()
        if (changed.isNotEmpty()) {
            for (r in client.fetch(href, changed.map(::resource), DavKind.CardDav)) {
                val name = nameOf(r.href)
                if (r.status == 404 || r.status == 410) {
                    missing -= name
                    gone += name
                    continue
                }
                val text = r.data ?: continue
                problems.carryOn {
                    val card = CardMapping.parse(text)
                    if (card != null && CardMapping.isGroup(card)) {
                        val group = CardMapping.readGroup(card)
                        if (group != null && method == GroupMethod.SeparateVCards) {
                            groupsDownloaded += DownloadedGroup(storeGroup(name, group, localGroups[name]), name, r.etag, group, text)
                        }
                    } else if (card != null) {
                        CardMapping
                            .readContact(
                                card,
                            )?.let { storeContact(name, r.etag, it, card, text, localRaws[name], groupsOf[it.uid].orEmpty()) }
                    }
                    missing -= name
                }
            }
        }
        // Not sent, though asked for: keep the old token, so the next sync asks again.
        if (missing.isNotEmpty() && changes != null) newToken = token
        if (missing.any { it in refetch }) problems.add(SyncException(SyncProblem.Other, "no data"))
        for (name in gone) {
            localRaws[name]?.let { resolver.delete(ContentUris.withAppendedId(rawUri, it.id), null, null) }
            localGroups[name]?.let { resolver.delete(ContentUris.withAppendedId(groupsUri, it.id), null, null) }
            file(name).delete()
        }
        // Group members by UID, now every contact is here.
        if (groupsDownloaded.isNotEmpty()) {
            val byUid = raws().filter { it.uid != null }.associate { it.uid!! to it.id }
            for (g in groupsDownloaded) {
                problems.carryOn {
                    setMembers(
                        g.id,
                        g.group.members
                            .mapNotNull { byUid[it] }
                            .toSet(),
                    )
                    keep(g.name, g.text)
                    resolver.update(
                        ContentUris.withAppendedId(groupsUri, g.id),
                        ContentValues().apply { put(Groups.SYNC1, g.etag) },
                        null,
                        null,
                    )
                }
            }
        }
        if (newToken != token) ContactsAccounts.setToken(context, account, newToken)
    }

    private class DownloadedGroup(
        val id: Long,
        val name: String,
        val etag: String?,
        val group: CardGroup,
        val text: String,
    )

    /**
     * Writes a group's row, without its ETag: that goes in once its members do. A sync interrupted
     * between the two fetches the group again, instead of sending the server one with members missing.
     */
    private fun storeGroup(
        name: String,
        group: CardGroup,
        existing: LocalGroup?,
    ): Long {
        val values =
            ContentValues().apply {
                put(Groups.ACCOUNT_NAME, account.name)
                put(Groups.ACCOUNT_TYPE, account.type)
                put(Groups.SOURCE_ID, name)
                putNull(Groups.SYNC1)
                put(Groups.SYNC2, group.uid)
                put(Groups.TITLE, group.name)
                put(Groups.GROUP_VISIBLE, 1)
                put(Groups.DIRTY, 0)
                put(Groups.DELETED, 0)
            }
        return if (existing != null) {
            resolver.update(ContentUris.withAppendedId(groupsUri, existing.id), values, null, null)
            existing.id
        } else {
            ContentUris.parseId(resolver.insert(groupsUri, values) ?: throw SyncException(SyncProblem.Other, "group insert"))
        }
    }

    /**
     * Writes a contact's rows as one transaction, so an interrupted sync leaves it whole. The photo
     * can't be part of it (it's written through a file), so the ETag goes in last: without one, the
     * next sync fetches the contact again.
     */
    private fun storeContact(
        name: String,
        etag: String?,
        contact: CardContact,
        card: Component,
        text: String,
        existing: LocalRaw?,
        groups: Set<Long>,
    ) {
        val photo = CardMapping.photo(card)
        val values =
            ContentValues().apply {
                put(RawContacts.SOURCE_ID, name)
                putNull(RawContacts.SYNC1)
                put(RawContacts.SYNC2, contact.uid)
                put(RawContacts.DIRTY, 0)
            }
        val operations = arrayListOf<ContentProviderOperation>()
        if (existing != null) {
            // Deleted here, but not to be deleted on the server: it comes back.
            if (existing.deleted) values.put(RawContacts.DELETED, 0)
            operations += ContentProviderOperation.newUpdate(ContentUris.withAppendedId(rawUri, existing.id)).withValues(values).build()
            // Its groups' own vCards say who's in them, so those rows stay.
            val kept = if (method == GroupMethod.SeparateVCards) listOf(GroupMembership.CONTENT_ITEM_TYPE) else emptyList()
            operations +=
                ContentProviderOperation
                    .newDelete(dataUri)
                    .withSelection(
                        (listOf("${Data.RAW_CONTACT_ID} = ?") + kept.map { "${Data.MIMETYPE} != ?" }).joinToString(" AND "),
                        (listOf(existing.id.toString()) + kept).toTypedArray(),
                    ).build()
        } else {
            values.put(RawContacts.ACCOUNT_NAME, account.name)
            values.put(RawContacts.ACCOUNT_TYPE, account.type)
            operations += ContentProviderOperation.newInsert(rawUri).withValues(values).build()
        }
        val memberships =
            when {
                method == GroupMethod.Categories -> categoryRows(contact.categories)
                existing == null -> groups.map(::membership)
                else -> emptyList()
            }
        val rows = dataRows(contact) + memberships
        rows.forEach { (mime, row) ->
            val insert = ContentProviderOperation.newInsert(dataUri).withValues(row).withValue(Data.MIMETYPE, mime)
            operations +=
                (
                    if (existing !=
                        null
                    ) {
                        insert.withValue(Data.RAW_CONTACT_ID, existing.id)
                    } else {
                        insert.withValueBackReference(Data.RAW_CONTACT_ID, 0)
                    }
                ).build()
        }
        val results = apply(operations)
        val id = existing?.id ?: ContentUris.parseId(results.first().uri ?: throw SyncException(SyncProblem.Other, "contact insert"))
        // As the provider keeps it, to tell an edit made while the photo is on its way.
        val stored = if (photo != null && isPicture(photo)) readContact(id, contact.uid) else null
        val written = stored != null && writePhoto(id, photo!!)
        keep(name, text)
        val arrived = written && photoArrives(id)
        val done =
            ContentValues().apply {
                put(RawContacts.SYNC1, etag)
                put(RawContacts.SYNC3, if (written && !arrived) PHOTO_ON_ITS_WAY else thumbnail(id)?.let(::hash))
            }
        if (!arrived || !clean(id, done) { readContact(id, contact.uid) == stored }) setRaw(id, done)
    }

    /**
     * Writes [values] and marks the contact clean: storing the photo marked it changed, and it would go
     * back to the server, scaled down. Not if [unchanged] says someone edited it meanwhile, or if it
     * changes before this is written (its version says so): false then, and the edit is still sent.
     */
    private fun clean(
        id: Long,
        values: ContentValues,
        unchanged: () -> Boolean,
    ): Boolean {
        val uri = ContentUris.withAppendedId(rawUri, id)
        val version =
            resolver.query(uri, arrayOf(RawContacts.VERSION), null, null, null)?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }
                ?: return false
        if (!unchanged()) return false
        return try {
            val _ =
                apply(
                    arrayListOf(
                        ContentProviderOperation.newAssertQuery(uri).withValue(RawContacts.VERSION, version).build(),
                        ContentProviderOperation
                            .newUpdate(uri)
                            .withValues(values)
                            .withValue(RawContacts.DIRTY, 0)
                            .build(),
                    ),
                )
            true
        } catch (_: SyncException) {
            false
        }
    }

    /** All of [operations] or none. What the provider won't take is this item's problem, not the sync's. */
    private fun apply(operations: ArrayList<ContentProviderOperation>): Array<ContentProviderResult> =
        try {
            resolver.applyBatch(ContactsContract.AUTHORITY, operations)
        } catch (e: OperationApplicationException) {
            throw SyncException(SyncProblem.Other, e.message, cause = e)
        } catch (e: RemoteException) {
            throw SyncException(SyncProblem.Other, e.message, cause = e)
        }

    // ---- contact rows ----

    /** The contact's data rows: each one's type and values. */
    private fun dataRows(c: CardContact): List<Pair<String, ContentValues>> {
        val rows = mutableListOf<Pair<String, ContentValues>>()

        fun insert(
            mime: String,
            values: ContentValues,
        ) {
            rows += mime to values
        }
        insert(
            StructuredName.CONTENT_ITEM_TYPE,
            ContentValues().apply {
                put(StructuredName.DISPLAY_NAME, c.formattedName.ifBlank { CardMapping.displayName(c) })
                put(StructuredName.GIVEN_NAME, c.given)
                put(StructuredName.FAMILY_NAME, c.family)
                put(StructuredName.MIDDLE_NAME, c.middle)
                put(StructuredName.PREFIX, c.prefix)
                put(StructuredName.SUFFIX, c.suffix)
            },
        )
        if (c.nickname.isNotBlank()) insert(Nickname.CONTENT_ITEM_TYPE, ContentValues().apply { put(Nickname.NAME, c.nickname) })
        c.phones.forEach { insert(Phone.CONTENT_ITEM_TYPE, typed(Phone.NUMBER, it)) }
        c.emails.forEach { insert(Email.CONTENT_ITEM_TYPE, typed(Email.ADDRESS, it)) }
        c.addresses.forEach { a ->
            insert(
                StructuredPostal.CONTENT_ITEM_TYPE,
                ContentValues().apply {
                    put(StructuredPostal.STREET, a.street)
                    put(StructuredPostal.POBOX, a.poBox)
                    put(StructuredPostal.CITY, a.city)
                    put(StructuredPostal.REGION, a.region)
                    put(StructuredPostal.POSTCODE, a.postcode)
                    put(StructuredPostal.COUNTRY, a.country)
                    put(StructuredPostal.TYPE, a.type)
                    put(StructuredPostal.LABEL, a.label)
                },
            )
        }
        if (c.organization.isNotBlank() || c.title.isNotBlank() || c.department.isNotBlank()) {
            insert(
                Organization.CONTENT_ITEM_TYPE,
                ContentValues().apply {
                    put(Organization.COMPANY, c.organization)
                    put(Organization.DEPARTMENT, c.department)
                    put(Organization.TITLE, c.title)
                },
            )
        }
        if (c.note.isNotBlank()) insert(Note.CONTENT_ITEM_TYPE, ContentValues().apply { put(Note.NOTE, c.note) })
        c.websites.forEach { insert(Website.CONTENT_ITEM_TYPE, ContentValues().apply { put(Website.URL, it) }) }
        c.birthday?.let { insert(Event.CONTENT_ITEM_TYPE, event(it, Event.TYPE_BIRTHDAY)) }
        c.anniversary?.let { insert(Event.CONTENT_ITEM_TYPE, event(it, Event.TYPE_ANNIVERSARY)) }
        c.relations.forEach { insert(Relation.CONTENT_ITEM_TYPE, typed(Relation.NAME, it)) }
        c.sip.forEach { insert(SIP_MIME, ContentValues().apply { put(Data.DATA1, it) }) }
        return rows
    }

    private fun typed(
        column: String,
        t: Typed,
    ) = ContentValues().apply {
        put(column, t.value)
        put(Data.DATA2, t.type)
        put(Data.DATA3, t.label)
    }

    private fun event(
        date: String,
        type: Int,
    ) = ContentValues().apply {
        put(Event.START_DATE, date)
        put(Event.TYPE, type)
    }

    /** The contact's data rows as a [CardContact] (groups as categories, for that method). */
    private fun readContact(
        raw: Long,
        uid: String,
    ): CardContact {
        var c = CardContact(uid)
        val phones = mutableListOf<Typed>()
        val emails = mutableListOf<Typed>()
        val addresses = mutableListOf<PostalAddress>()
        val websites = mutableListOf<String>()
        val relations = mutableListOf<Typed>()
        val sip = mutableListOf<String>()
        val groupIds = mutableListOf<Long>()
        resolver
            .query(
                dataUri,
                arrayOf(
                    Data.MIMETYPE,
                    Data.DATA1,
                    Data.DATA2,
                    Data.DATA3,
                    Data.DATA4,
                    Data.DATA5,
                    Data.DATA6,
                    Data.DATA7,
                    Data.DATA8,
                    Data.DATA9,
                    Data.DATA10,
                ),
                "${Data.RAW_CONTACT_ID} = ?",
                arrayOf(raw.toString()),
                null,
            )?.use { r ->
                fun s(i: Int) = r.getString(i).orEmpty()

                fun typed() = Typed(s(1), r.getInt(2), r.getString(3)?.ifBlank { null })
                while (r.moveToNext()) {
                    when (r.getString(0)) {
                        StructuredName.CONTENT_ITEM_TYPE -> {
                            // DATA1 display, 2 given, 3 family, 4 prefix, 5 middle, 6 suffix.
                            c = c.copy(formattedName = s(1), given = s(2), family = s(3), prefix = s(4), middle = s(5), suffix = s(6))
                        }

                        Nickname.CONTENT_ITEM_TYPE -> {
                            c = c.copy(nickname = s(1))
                        }

                        Phone.CONTENT_ITEM_TYPE -> {
                            phones += typed()
                        }

                        Email.CONTENT_ITEM_TYPE -> {
                            emails += typed()
                        }

                        StructuredPostal.CONTENT_ITEM_TYPE -> {
                            // DATA4 street, 5 pobox, 7 city, 8 region, 9 postcode, 10 country.
                            addresses += PostalAddress(s(4), s(5), s(7), s(8), s(9), s(10), r.getInt(2), r.getString(3)?.ifBlank { null })
                        }

                        Organization.CONTENT_ITEM_TYPE -> {
                            // DATA1 company, 4 title, 5 department.
                            c = c.copy(organization = s(1), title = s(4), department = s(5))
                        }

                        Note.CONTENT_ITEM_TYPE -> {
                            c = c.copy(note = s(1))
                        }

                        Website.CONTENT_ITEM_TYPE -> {
                            websites += s(1)
                        }

                        Event.CONTENT_ITEM_TYPE -> {
                            when (r.getInt(2)) {
                                Event.TYPE_BIRTHDAY -> c = c.copy(birthday = s(1))
                                Event.TYPE_ANNIVERSARY -> c = c.copy(anniversary = s(1))
                            }
                        }

                        Relation.CONTENT_ITEM_TYPE -> {
                            relations += typed()
                        }

                        SIP_MIME -> {
                            sip += s(1)
                        }

                        GroupMembership.CONTENT_ITEM_TYPE -> {
                            r.getString(1)?.toLongOrNull()?.let { groupIds += it }
                        }
                    }
                }
            }
        val categories =
            if (method == GroupMethod.Categories) {
                val titles = groups().associate { it.id to it.title }
                groupIds.mapNotNull { titles[it] }
            } else {
                emptyList()
            }
        return c.copy(
            phones = phones,
            emails = emails,
            addresses = addresses,
            websites = websites,
            relations = relations,
            sip = sip,
            categories = categories,
            formattedName = c.formattedName.ifBlank { CardMapping.displayName(c) },
        )
    }

    // ---- groups ----

    private fun members(groupId: Long): List<Long> {
        val out = mutableListOf<Long>()
        resolver
            .query(
                dataUri,
                arrayOf(Data.RAW_CONTACT_ID),
                "${Data.MIMETYPE} = ? AND ${GroupMembership.GROUP_ROW_ID} = ?",
                arrayOf(GroupMembership.CONTENT_ITEM_TYPE, groupId.toString()),
                null,
            )?.use { c -> while (c.moveToNext()) out += c.getLong(0) }
        return out
    }

    private fun setMembers(
        groupId: Long,
        rawIds: Set<Long>,
    ) {
        val now = members(groupId).toSet()
        val removed =
            (now - rawIds).map { raw ->
                ContentProviderOperation
                    .newDelete(dataUri)
                    .withSelection(
                        "${Data.RAW_CONTACT_ID} = ? AND ${Data.MIMETYPE} = ? AND ${GroupMembership.GROUP_ROW_ID} = ?",
                        arrayOf(raw.toString(), GroupMembership.CONTENT_ITEM_TYPE, groupId.toString()),
                    ).build()
            }
        val added =
            (rawIds - now).map { raw ->
                ContentProviderOperation
                    .newInsert(dataUri)
                    .withValue(Data.RAW_CONTACT_ID, raw)
                    .withValue(Data.MIMETYPE, GroupMembership.CONTENT_ITEM_TYPE)
                    .withValue(GroupMembership.GROUP_ROW_ID, groupId)
                    .build()
            }
        // In parts, to stay well under Binder's 1 MB for a big group.
        (removed + added).chunked(BATCH).forEach { val _ = apply(ArrayList(it)) }
    }

    private fun membership(groupId: Long) =
        GroupMembership.CONTENT_ITEM_TYPE to ContentValues().apply { put(GroupMembership.GROUP_ROW_ID, groupId) }

    /** Categories method: memberships in exactly the groups named, made here as needed. */
    private fun categoryRows(titles: List<String>): List<Pair<String, ContentValues>> {
        if (titles.isEmpty()) return emptyList()
        val existing = groups().filter { !it.deleted }.associateBy { it.title }
        return titles.mapNotNull { title ->
            val id =
                existing[title]?.id ?: ContentUris.parseId(
                    resolver.insert(
                        groupsUri,
                        ContentValues().apply {
                            put(Groups.ACCOUNT_NAME, account.name)
                            put(Groups.ACCOUNT_TYPE, account.type)
                            put(Groups.TITLE, title)
                            put(Groups.GROUP_VISIBLE, 1)
                        },
                    ) ?: return@mapNotNull null,
                )
            membership(id)
        }
    }

    // ---- photos ----

    private fun displayPhotoUri(raw: Long): Uri =
        ContactsAccounts.asSyncAdapter(
            Uri.withAppendedPath(ContentUris.withAppendedId(RawContacts.CONTENT_URI, raw), RawContacts.DisplayPhoto.CONTENT_DIRECTORY),
            account,
        )

    /** Hands the photo to the provider, full size; it makes the thumbnail. False if it wouldn't take it. */
    private fun writePhoto(
        raw: Long,
        bytes: ByteArray,
    ): Boolean =
        runCatching {
            resolver.openAssetFileDescriptor(displayPhotoUri(raw), "rw")?.use { fd -> fd.createOutputStream().use { it.write(bytes) } } !=
                null
        }.getOrDefault(false)

    /** Waits for the provider to store the photo written (it does so by itself, some time after); false if it doesn't. */
    private fun photoArrives(raw: Long): Boolean {
        val end = System.nanoTime() + photoWaitMs * 1_000_000
        while (thumbnail(raw) == null) {
            if (System.nanoTime() - end >= 0) return false
            Thread.sleep(PHOTO_CHECK_MS)
        }
        return true
    }

    private fun isPicture(bytes: ByteArray): Boolean {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val _ = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        return bounds.outWidth > 0
    }

    private fun displayPhoto(raw: Long): ByteArray? =
        runCatching {
            resolver.openAssetFileDescriptor(displayPhotoUri(raw), "r")?.use { fd -> fd.createInputStream().use { it.readBytes() } }
        }.getOrNull()

    /** The small photo the provider keeps in the photo row (changes whenever the photo does). */
    private fun thumbnail(raw: Long): ByteArray? =
        resolver
            .query(
                dataUri,
                arrayOf(Photo.PHOTO),
                "${Data.RAW_CONTACT_ID} = ? AND ${Data.MIMETYPE} = ?",
                arrayOf(raw.toString(), Photo.CONTENT_ITEM_TYPE),
                null,
            )?.use { c -> if (c.moveToFirst()) c.getBlob(0) else null }

    // ---- helpers ----

    private fun setRaw(
        id: Long,
        values: ContentValues,
    ) = resolver.update(ContentUris.withAppendedId(rawUri, id), values, null, null)

    private fun resource(name: String) = Dav.resolve(if (href.endsWith("/")) href else "$href/", name)

    private fun nameOf(h: String) = URI(h).rawPath.trimEnd('/').substringAfterLast('/')

    private fun file(name: String) = File(store, hash(name.toByteArray()).take(32) + ".vcf")

    /** Keeps the server's copy. Never half of it: what the phone doesn't show goes back to the server from here. */
    private fun keep(
        name: String,
        text: String,
    ) = DataFile(file(name)).write(text)

    private fun saved(name: String): Component? =
        file(name)
            .takeIf {
                it.exists()
            }?.let { runCatching { CardMapping.parse(it.readText()) }.getOrNull() }

    private fun hash(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private companion object {
        // SipAddress is deprecated in API 37; its rows are still stored and read as this type.
        const val SIP_MIME = "vnd.android.cursor.item/sip_address"

        /** Operations in one transaction. */
        const val BATCH = 400

        /** SYNC3 when the provider hadn't stored the downloaded photo in time. */
        const val PHOTO_ON_ITS_WAY = "pending"
        const val PHOTO_CHECK_MS = 25L
    }
}
