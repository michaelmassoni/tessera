package io.github.michaelmassoni.tessera.notes.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import io.github.michaelmassoni.tessera.core.dav.DavAccountStore
import io.github.michaelmassoni.tessera.core.dav.DavSignIn
import io.github.michaelmassoni.tessera.core.dav.SyncException
import io.github.michaelmassoni.tessera.core.dav.SyncProblem
import io.github.michaelmassoni.tessera.core.dav.SyncSchedule
import io.github.michaelmassoni.tessera.core.settings.AppBackup
import io.github.michaelmassoni.tessera.notes.R
import io.github.michaelmassoni.tessera.notes.data.NoteImages
import io.github.michaelmassoni.tessera.notes.notes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** Notes' account on a file server, in `notes_account.xml` (left out of every backup). */
class NotesAccountStore(
    context: Context,
) : DavAccountStore(context, "notes_account", "notes_server_password")

/** Signing in and out, and when to sync (docs/notes.md, Sync). */
object NotesSync {
    /** The folder in the person's files that notes go in: the one Nextcloud Notes uses too. */
    const val FOLDER = "Notes"

    val schedule = SyncSchedule(NotesSyncWorker::class.java)

    /** The note open in the editor, which a sync leaves alone. */
    @Volatile var editing: String? = null
        private set

    /** The last sync had something for the note being edited. */
    @Volatile var waiting = false

    internal val lock = Mutex()

    // Outside backups: see [NoteSyncer].
    internal fun stateFile(context: Context) = File(context.noBackupFilesDir, "notes-sync.json")

    /** Checks the login, finds the person's files, and saves the account. */
    suspend fun signIn(
        context: Context,
        address: String,
        username: String,
        password: String,
    ): Result<Unit> =
        withContext(Dispatchers.IO) {
            DavSignIn.discoverFiles(address, username, password).map { account ->
                lock.withLock {
                    // Nothing is agreed with this server yet: notes that are the same get matched.
                    stateFile(context).delete()
                    NotesAccountStore(context).save(account.copy(home = "${account.home}$FOLDER/"), password)
                }
            }
        }

    fun start(context: Context) {
        schedule.apply(context)
        schedule.soon(context, delaySeconds = 0)
    }

    /** Stops syncing. The notes stay on this phone and on the server. */
    fun signOut(context: Context) {
        schedule.cancel(context)
        NotesAccountStore(context).signOut()
        stateFile(context).delete()
    }

    /** The notes changed: syncs soon if any of it is news to the server. Call off the main thread. */
    fun notesChanged(context: Context) {
        if (!context.notes.loaded.value || NotesAccountStore(context).account == null) return
        if (NoteSyncer.hasChanges(stateFile(context), context.notes.notes.value)) schedule.afterLocalChange(context)
    }

    fun setEditing(
        context: Context,
        id: String?,
    ) {
        if (id == editing) return
        editing = id
        if (waiting) {
            waiting = false
            schedule.soon(context)
        }
    }
}

/** One sync of the notes. Retried later when the server can't be reached. */
class NotesSyncWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result =
        withContext(Dispatchers.IO) {
            val context = applicationContext
            // The periodic sync and "sync soon" never run at once.
            NotesSync.lock.withLock {
                val store = NotesAccountStore(context)
                val folder = store.account?.home ?: return@withContext Result.success()
                val client = store.client() ?: return@withContext Result.success()
                val state = NotesSync.stateFile(context)
                // After a restore the notes are older than the state: it would take the missing ones for deleted.
                if (AppBackup.restoredAt(context) != null) {
                    state.delete()
                    AppBackup.consumeRestored(context)
                }
                val syncer =
                    NoteSyncer(
                        context.notes,
                        client,
                        folder,
                        state,
                        NoteImages.dir(context),
                        editing = { NotesSync.editing },
                        conflictTitle = {
                            if (it.isBlank()) {
                                context.getString(
                                    R.string.sync_conflict,
                                )
                            } else {
                                context.getString(R.string.sync_conflict_title, it)
                            }
                        },
                    )
                try {
                    syncer.sync()
                    store.lastSync = System.currentTimeMillis()
                    store.lastProblem = null
                    Result.success()
                } catch (e: SyncException) {
                    store.lastProblem = e.problem.name
                    if (e.problem == SyncProblem.Unreachable) Result.retry() else Result.failure()
                } finally {
                    NotesSync.waiting = syncer.waiting
                }
            }
        }
}
