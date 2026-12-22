package io.github.michaelmassoni.tessera.contacts.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import io.github.michaelmassoni.tessera.core.dav.DavClient
import io.github.michaelmassoni.tessera.core.dav.SyncException
import io.github.michaelmassoni.tessera.core.dav.SyncProblem
import io.github.michaelmassoni.tessera.core.dav.SyncProblems
import io.github.michaelmassoni.tessera.core.dav.SyncSchedule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * One sync of every synced address book. A pending change of group method is applied here: local
 * changes go up the old way, then each address book is read again from the server the new way.
 * Retried later when the server can't be reached.
 */
class ContactsSyncWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result =
        withContext(Dispatchers.IO) {
            val store = ContactsDavStore(applicationContext)
            val client = store.client() ?: return@withContext Result.success()
            try {
                lock.withLock { syncAll(applicationContext, client) }
                store.lastSync = System.currentTimeMillis()
                store.lastProblem = null
                Result.success()
            } catch (e: SyncException) {
                store.lastProblem = e.problem.name
                if (e.problem == SyncProblem.Unreachable) Result.retry() else Result.failure()
            }
        }

    companion object {
        private val lock = Mutex()

        /** Every address book, then the change of group method if one is waiting. */
        internal fun syncAll(
            context: Context,
            client: DavClient,
        ) {
            val method = ContactsAccounts.groupMethod(context)
            val next = ContactsAccounts.pendingGroupMethod(context)
            val accounts = ContactsAccounts.accounts(context)
            val problems = SyncProblems()
            accounts.forEach { problems.carryOn { ContactsSync(context, it, client, method).sync() } }
            // Reading the address books again would lose what the server refused: change the method another time.
            problems.report()
            if (next == null) return
            for (account in accounts) {
                ContactsSync(context, account, client, next).apply {
                    wipe()
                    sync()
                }
            }
            ContactsAccounts.completeGroupMethod(context, next)
        }

        /** Periodic (as Settings say), soon after changes, and now. */
        val schedule = SyncSchedule(ContactsSyncWorker::class.java)
    }
}
