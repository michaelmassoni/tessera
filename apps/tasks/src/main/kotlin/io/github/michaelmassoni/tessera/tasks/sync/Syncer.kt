package io.github.michaelmassoni.tessera.tasks.sync

import io.github.michaelmassoni.tessera.core.dav.DavClient
import io.github.michaelmassoni.tessera.core.dav.DavResponse
import io.github.michaelmassoni.tessera.core.dav.SyncProblems
import io.github.michaelmassoni.tessera.core.dav.isDeleted
import io.github.michaelmassoni.tessera.core.dav.isSuccess
import io.github.michaelmassoni.tessera.tasks.data.TaskData
import io.github.michaelmassoni.tessera.tasks.data.TaskStore
import io.github.michaelmassoni.tessera.tasks.engine.Merge
import io.github.michaelmassoni.tessera.tasks.engine.Task
import io.github.michaelmassoni.tessera.tasks.engine.VTodo
import java.net.URLEncoder
import java.time.ZoneId
import java.util.UUID

/**
 * Syncs the store's server lists with their CalDAV collections: this phone's changes go up, the
 * server's come down, and a task changed on both sides is merged field by field ([Merge]).
 * What the server refuses stays here, still to be sent, while the rest syncs; the sync then ends with
 * that problem.
 */
class Syncer(
    private val store: TaskStore,
    private val client: DavClient,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val now: () -> Long = System::currentTimeMillis,
) {
    fun syncAll() {
        val problems = SyncProblems()
        store.data.value.lists
            .filter { it.synced }
            .forEach { problems.carryOn { sync(it.id) } }
        problems.report()
    }

    fun sync(listId: String) {
        val problems = SyncProblems()
        val refused = push(listId, problems)
        pull(listId, refused.restore)
        // A merge leaves this phone's side of a conflict to send.
        val _ = push(listId, problems, skip = refused.ids)
        problems.report()
    }

    private fun collectionOf(listId: String) =
        store.data.value
            .list(listId)
            ?.href

    /** What the server wouldn't take: the tasks' ids, and the resources it won't delete, to bring back. */
    private class Refused {
        val ids = mutableSetOf<String>()
        val restore = mutableSetOf<String>()
    }

    private fun push(
        listId: String,
        problems: SyncProblems,
        skip: Set<String> = emptySet(),
    ): Refused {
        val refused = Refused()
        val collection = collectionOf(listId) ?: return refused
        val pending =
            store.data.value.tasks
                .filter { it.listId == listId && (it.dirty || it.deleted) && it.id !in skip }
        for (t in pending) {
            problems.carryOn { if (t.deleted) delete(t, refused, problems) else upload(t, collection, refused, problems) }
        }
        return refused
    }

    private fun delete(
        t: Task,
        refused: Refused,
        problems: SyncProblems,
    ) {
        if (t.href != null) {
            var reply = client.delete(t.href, t.etag)
            // Deleting wins over an edit made elsewhere meanwhile.
            if (reply.code == 412) reply = client.delete(t.href, null)
            if (!reply.isDeleted) {
                refused.ids += t.id
                // Not allowed to delete it: it comes back. Otherwise it stays deleted here, to try again.
                if (reply.code == 403) refused.restore += t.href
                problems.refused("DELETE", reply)
                return
            }
        }
        store.update { d -> d.copy(tasks = d.tasks.filterNot { it.id == t.id && it.listId == t.listId && it.deleted }) }
    }

    private fun upload(
        t: Task,
        collection: String,
        refused: Refused,
        problems: SyncProblems,
    ) {
        // A task moved here from another list is created here, then removed there.
        val moved = t.href != null && !t.href.startsWith(collection)
        val href = if (t.href == null || moved) collection.trimEnd('/') + "/" + URLEncoder.encode(t.id, "UTF-8") + ".ics" else t.href
        val body = VTodo.write(t, now(), zone())
        val reply = client.put(href, body, if (t.href == null || moved) null else t.etag)
        when {
            reply.isSuccess -> {
                // The old list's copy, as a deleted task of that list until the server has removed it.
                val old = if (moved) t.copy(id = UUID.randomUUID().toString(), listId = listHolding(t.href), deleted = true) else null
                store.update { d ->
                    d
                        .replace(t.id) { current ->
                            current.copy(
                                href = href,
                                etag = reply.etag,
                                ical = body,
                                dirty =
                                    current != t,
                            )
                        }.let { if (old != null && old.listId.isNotEmpty()) it.copy(tasks = it.tasks + old) else it }
                }
                // A refusal is the old list's to deal with, at its next push.
                if (old != null) delete(old, Refused(), problems)
            }

            // Changed on the server since we last saw it (or a task with this id is already there):
            // the pull fetches it and merges.
            reply.code == 412 -> {
                store.update { d -> d.replace(t.id) { it.copy(href = href) } }
            }

            // Refused (a read-only list, something in the task it won't take, an error): the edit stays, to be sent again.
            else -> {
                refused.ids += t.id
                problems.refused("PUT", reply)
            }
        }
    }

    /** The list whose collection holds [href], or "" if it's no longer here. */
    private fun listHolding(href: String) =
        store.data.value.lists
            .firstOrNull { l -> l.href != null && href.startsWith(l.href.trimEnd('/') + "/") }
            ?.id
            .orEmpty()

    /** Brings down the server's changes, and its copies of [restore] (deleted here, but not to be deleted there). */
    private fun pull(
        listId: String,
        restore: Set<String>,
    ) {
        val list = store.data.value.list(listId) ?: return
        val collection = list.href ?: return
        // What changed since the last sync; with no usable token, every task and its etag.
        var changes = client.changes(collection, list.syncToken)
        var full = list.syncToken == null
        if (changes == null && list.syncToken != null) {
            // The server no longer knows the token: start again from nothing.
            changes = client.changes(collection, null)
            full = true
        }
        if (changes == null) full = true
        val present: List<DavResponse> = changes?.responses?.filter { it.status in 200..299 } ?: client.etags(collection)
        val gone =
            changes
                ?.responses
                ?.filter { it.status == 404 }
                ?.map { it.href }
                .orEmpty()
        val known =
            store.data.value.tasks
                .filter { it.listId == listId }
                .associateBy { it.href }
        val toFetch = (present.filter { r -> r.etag == null || known[r.href]?.etag != r.etag }.map { it.href } + restore).distinct()
        val fetched = if (toFetch.isEmpty()) emptyList() else client.fetch(collection, toFetch)
        val serverHrefs = present.map { it.href }.toSet()
        // Not sent, though asked for: keep the old token, so the next sync asks again.
        val missing = toFetch - fetched.filter { it.data != null || it.status == 404 || it.status == 410 }.map { it.href }.toSet()
        val token = if (missing.isEmpty()) changes?.syncToken else list.syncToken.takeUnless { full }
        store.update { d ->
            var tasks = d.tasks
            for (r in fetched) {
                val text = r.data ?: continue
                val remote = VTodo.read(text, listId, zone())?.copy(href = r.href, etag = r.etag) ?: continue
                val local = tasks.firstOrNull { it.href == r.href } ?: tasks.firstOrNull { it.id == remote.id && it.listId == listId }
                tasks =
                    when {
                        local == null -> {
                            tasks + remote
                        }

                        // Deleted here: the next push removes it from the server, unless that's not allowed.
                        local.deleted -> {
                            if (r.href in restore) tasks.map { if (it === local) remote.copy(id = local.id) else it } else tasks
                        }

                        local.dirty -> {
                            val base = local.ical?.let { VTodo.read(it, listId, zone()) }
                            tasks.map { if (it === local) Merge.merge(base, local, remote).copy(id = local.id) else it }
                        }

                        else -> {
                            tasks.map { if (it === local) remote.copy(id = local.id, snoozedUntil = local.snoozedUntil) else it }
                        }
                    }
            }

            // Deleted on the server: gone here too, unless changed here since (then it's made again).
            fun removedOnServer(t: Task) = t.listId == listId && t.href != null && (t.href in gone || (full && t.href !in serverHrefs))
            tasks =
                tasks.mapNotNull { t ->
                    when {
                        !removedOnServer(t) -> t
                        t.dirty && !t.deleted -> t.copy(href = null, etag = null, ical = null)
                        else -> null
                    }
                }
            d.copy(tasks = tasks, lists = d.lists.map { if (it.id == listId) it.copy(syncToken = token) else it })
        }
    }

    private fun TaskData.replace(
        id: String,
        change: (Task) -> Task,
    ) = copy(tasks = tasks.map { if (it.id == id) change(it) else it })
}
