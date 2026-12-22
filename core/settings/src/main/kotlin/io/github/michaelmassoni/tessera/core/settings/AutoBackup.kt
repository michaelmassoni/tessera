package io.github.michaelmassoni.tessera.core.settings

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.util.Base64
import android.util.Log
import androidx.core.net.toUri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/**
 * Backs up every Tessera app on a schedule, to a folder the person picked (docs/backup.md, Automatic
 * backups). The app it was turned on in runs it; the others only show that. Its functions block
 * unless they say otherwise: call them off the main thread.
 */
class AutoBackup private constructor(
    private val app: Context,
) {
    private val file = DataFile(File(app.noBackupFilesDir, "auto-backup.properties"))
    private val box = SecretBox("tessera_auto_backup")
    private val resolver = app.contentResolver
    private val current = MutableStateFlow<AutoBackupState?>(null)

    /** Null until [load] has read it. */
    val state: StateFlow<AutoBackupState?> = current

    /** Asked to stop: Android ended the job's time. */
    @Volatile private var stopped = false

    @Synchronized
    fun load(): AutoBackupState =
        current.value ?: (file.readOrNull(AutoBackupState::decode) ?: AutoBackupState()).also { current.value = it }

    @Synchronized
    private fun change(edit: (AutoBackupState) -> AutoBackupState): AutoBackupState {
        val next = edit(load())
        current.value = next
        if (!file.tryWrite(next.encode())) Log.w(TAG, "Couldn't save the automatic backup settings")
        return next
    }

    /** Backs up to [tree] from now on, and turns automatic backups on. */
    fun useFolder(tree: Uri) {
        val before = load().folder
        if (before != null && before != tree.toString()) release(before)
        resolver.takePersistableUriPermission(tree, ACCESS)
        val name = runCatching { folderName(tree) }.getOrNull().orEmpty()
        change {
            it.copy(
                on = true,
                folder = tree.toString(),
                folderName = name,
                problem = null,
                failures = 0,
                told = false,
                missed = emptyList(),
                // This app may no longer touch what it left in the old folder: it stays there.
                made = if (before == tree.toString()) it.made else emptyList(),
                writing = null,
            )
        }
        forget()
        schedule()
    }

    fun turnOff() {
        change { it.copy(on = false, problem = null, failures = 0, told = false, missed = emptyList()) }
        app.getSystemService(JobScheduler::class.java).cancel(JOB)
        forget()
    }

    fun setInterval(interval: BackupInterval) {
        change { it.copy(interval = interval) }
    }

    /** Encrypts backups from the next one on; null stops that. Slow: it makes the key. */
    fun setPassword(password: String?) {
        val key = password?.let { BackupKey.of(it) }
        val sealed = key?.let { box.seal(it.key.base64()) }
        change {
            it.copy(
                sealedKey = sealed,
                salt = key?.salt?.base64().orEmpty(),
                iterations = key?.iterations ?: 0,
                problem = it.problem.takeIf { p -> p != AutoBackupProblem.Password },
                told = it.told && it.problem != AutoBackupProblem.Password,
            )
        }
        if (load().problem == null) forget()
    }

    /** Puts the job back if it's gone: a force stop clears an app's jobs. */
    fun ensureScheduled() {
        if (load().on && app.getSystemService(JobScheduler::class.java).getPendingJob(JOB) == null) schedule()
    }

    private fun schedule() {
        val job =
            JobInfo
                .Builder(JOB, ComponentName(app, AutoBackupJob::class.java))
                // Twice a day it looks whether a backup is due, so one that failed is tried again soon.
                .setPeriodic(TimeUnit.HOURS.toMillis(12))
                .setPersisted(true)
                .setRequiresBatteryNotLow(true)
                .build()
        app.getSystemService(JobScheduler::class.java).schedule(job)
    }

    internal fun stop() {
        stopped = true
    }

    /** Makes a backup if one is due. */
    internal fun runIfDue() {
        synchronized(oneAtATime) {
            val s = load()
            if (s.on && (s.running || AutoBackupRules.due(s.interval, s.lastGood, System.currentTimeMillis()))) run()
        }
    }

    /** Makes a backup now. @return whether every app is in it. */
    fun run(): Boolean =
        synchronized(oneAtATime) {
            stopped = false
            val before = load()
            if (!before.on) return false
            // Still marked as running: Android stopped or killed the last one. If it always does, that has to show.
            if (before.running) finish(AutoBackupProblem.Failed)
            before.writing?.let(::delete)
            change { it.copy(running = true, writing = null) }
            val (problem, missed) =
                try {
                    write()
                } catch (e: Exception) {
                    Log.w(TAG, "The automatic backup failed", e)
                    (if (e is Gone) AutoBackupProblem.Folder else AutoBackupProblem.Failed) to emptyList()
                }
            finish(problem, missed)
            problem == null
        }

    /** @return what's wrong, if anything, and the apps that failed. */
    private fun write(): Pair<AutoBackupProblem?, List<String>> {
        val s = load()
        val key =
            s.sealedKey?.let { sealed ->
                // Never fall back to a file anyone can read.
                val open = box.open(sealed) ?: return AutoBackupProblem.Password to emptyList()
                BackupKey(s.salt.bytes(), s.iterations, open.bytes())
            }
        val tree = s.folder?.toUri() ?: return AutoBackupProblem.Folder to emptyList()
        val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        if (runCatching { folderName(tree) }.getOrNull() == null) throw Gone()
        val flows = BackupFlows(app)
        val name = AutoBackupRules.fileName(System.currentTimeMillis(), ZoneId.systemDefault(), encrypted = key != null)
        val target =
            DocumentsContract.createDocument(resolver, folder, if (key == null) "application/zip" else "application/octet-stream", name)
                ?: throw IOException("Couldn't create the backup")
        change { it.copy(writing = target.toString()) }
        val results =
            try {
                val raw = resolver.openOutputStream(target, "wt") ?: throw IOException("Couldn't open the backup")
                val out = Stoppable(raw)
                (if (key == null) out else EncryptedBackup.output(out, key)).use { flows.writeAll(it, off = leftOut(s), temp = TEMP) }
            } catch (e: Exception) {
                delete(target.toString())
                throw e
            }
        val missed = results.filter { it.outcome == AppResult.Outcome.Failed && !it.unreachable }.map { it.label }
        val leftOut = results.filter { it.outcome == AppResult.Outcome.LeftOut || it.unreachable }.map { it.label }
        if (results.none { it.outcome == AppResult.Outcome.BackedUp }) {
            delete(target.toString())
            change { it.copy(writing = null, leftOut = leftOut) }
            return (if (missed.isEmpty()) AutoBackupProblem.Nothing else AutoBackupProblem.Failed) to missed
        }
        val made = s.made + MadeBackup(target.toString(), complete = missed.isEmpty())
        val outdated = AutoBackupRules.outdated(made)
        change { it.copy(writing = null, made = made - outdated.toSet(), leftOut = leftOut) }
        outdated.forEach { delete(it.uri) }
        return (if (missed.isEmpty()) null else AutoBackupProblem.Failed) to missed
    }

    private fun finish(
        problem: AutoBackupProblem?,
        missed: List<String> = emptyList(),
    ) {
        if (problem == null) {
            change {
                it.copy(
                    running = false,
                    lastGood = System.currentTimeMillis(),
                    problem = null,
                    missed = emptyList(),
                    failures = 0,
                    told = false,
                )
            }
            forget()
            return
        }
        val failures = load().failures + 1
        val told = load().told && load().problem == problem
        val tell = AutoBackupRules.shouldNotify(problem, failures, told)
        change { it.copy(running = false, problem = problem, missed = missed, failures = failures, told = told || tell) }
        if (tell) notify(problem, missed)
    }

    private fun delete(document: String) {
        runCatching { DocumentsContract.deleteDocument(resolver, document.toUri()) }
            .onFailure { Log.w(TAG, "Couldn't delete an old automatic backup", it) }
    }

    /** The folder's name, or null if it isn't there or may no longer be read. */
    private fun folderName(tree: Uri): String? {
        val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        return resolver.query(folder, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0).orEmpty() else null
        }
    }

    private fun release(tree: String) {
        val _ = runCatching { resolver.releasePersistableUriPermission(tree.toUri(), ACCESS) }
    }

    // ---- Notification ----

    private fun notify(
        problem: AutoBackupProblem,
        missed: List<String>,
    ) {
        val manager = app.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, app.getString(R.string.auto_backup_channel), NotificationManager.IMPORTANCE_DEFAULT),
        )
        val text = describe(app, problem, missed)
        val notification =
            Notification
                .Builder(app, CHANNEL)
                .setSmallIcon(DesignR.drawable.ic_settings_backup_restore)
                .setContentTitle(app.getString(R.string.auto_backup_failed_title))
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setContentIntent(
                    settingsIntent(app, app.packageName)?.let {
                        PendingIntent.getActivity(app, JOB, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                    },
                ).build()
        // Without the permission Android drops it; the page still shows the problem.
        manager.notify(CHANNEL, 0, notification)
    }

    private fun forget() = app.getSystemService(NotificationManager::class.java).cancel(CHANNEL, 0)

    /** Ends the writing once the job has to stop. */
    private inner class Stoppable(
        private val out: OutputStream,
    ) : OutputStream() {
        private fun check() {
            if (stopped) throw IOException("Stopped by Android")
        }

        override fun write(b: Int) {
            check()
            out.write(b)
        }

        override fun write(
            b: ByteArray,
            off: Int,
            len: Int,
        ) {
            check()
            out.write(b, off, len)
        }

        override fun flush() = out.flush()

        override fun close() = out.close()
    }

    private class Gone : IOException("The backup folder is gone")

    companion object {
        /** High, so it isn't one of WorkManager's, which count up from 0. */
        private const val JOB = 0x7E55BAC
        private const val TAG = "TesseraAutoBackup"
        private const val CHANNEL = "tessera_auto_backup"
        private const val TEMP = "auto-out.zip"
        private const val ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        private val oneAtATime = Any()

        // Holds only the application context (see get), which lives as long as the process.
        @SuppressLint("StaticFieldLeak")
        @Volatile
        private var instance: AutoBackup? = null

        fun get(context: Context): AutoBackup =
            instance ?: synchronized(this) { instance ?: AutoBackup(context.applicationContext).also { instance = it } }

        /** Apps a backup leaves out: Authenticator's keys never go into a file anyone can read. */
        internal fun leftOut(state: AutoBackupState): Set<String> =
            if (state.encrypted) emptySet() else setOf(BackupCandidate.AUTHENTICATOR)

        internal fun describe(
            context: Context,
            problem: AutoBackupProblem,
            missed: List<String>,
        ): String =
            when {
                problem == AutoBackupProblem.Folder -> context.getString(R.string.auto_backup_problem_folder)
                problem == AutoBackupProblem.Password -> context.getString(R.string.auto_backup_problem_password)
                problem == AutoBackupProblem.Nothing -> context.getString(R.string.auto_backup_problem_nothing)
                missed.isNotEmpty() -> context.getString(R.string.auto_backup_problem_missed, missed.joinToString(", "))
                else -> context.getString(R.string.auto_backup_problem_failed)
            }

        /** Opens the automatic backups page of [packageName], a Tessera app. */
        internal fun settingsIntent(
            context: Context,
            packageName: String,
        ): Intent? =
            Intent(Intent.ACTION_APPLICATION_PREFERENCES)
                .setPackage(packageName)
                .takeIf { it.resolveActivity(context.packageManager) != null }
                ?.putExtra(SettingsCategory.EXTRA, SettingsCategory.AUTO_BACKUP)

        private fun ByteArray.base64() = Base64.encodeToString(this, Base64.NO_WRAP)

        private fun String.bytes() = Base64.decode(this, Base64.NO_WRAP)
    }
}

/** Looks twice a day whether a backup is due. */
class AutoBackupJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters): Boolean {
        scope.launch {
            AutoBackup.get(this@AutoBackupJob).runIfDue()
            withContext(Dispatchers.Main) { jobFinished(params, false) }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        AutoBackup.get(this).stop()
        return true
    }
}

/** Another Tessera app that makes the automatic backups, asked through its settings provider. */
data class AutoBackupElsewhere(
    val packageName: String,
    val label: String,
    val lastGood: Long?,
    val problem: Boolean,
) {
    companion object {
        /** The app that runs them, if another one does. Starts apps that aren't running: call off the main thread. */
        fun find(context: Context): AutoBackupElsewhere? =
            SuiteBackup(context).peers().firstNotNullOfOrNull { peer ->
                runCatching {
                    context.contentResolver.acquireUnstableContentProviderClient(peer.authority)?.use {
                        it.call(SharedSettingsProvider.METHOD_AUTO_BACKUP, null, null)
                    }
                }.getOrNull()?.takeIf { it.getBoolean(KEY_ON) }?.let {
                    AutoBackupElsewhere(
                        peer.packageName,
                        peer.label,
                        it.getLong(KEY_LAST).takeIf { t ->
                            t > 0
                        },
                        it.getBoolean(KEY_PROBLEM),
                    )
                }
            }

        internal fun answer(state: AutoBackupState) =
            Bundle().apply {
                putBoolean(KEY_ON, state.on)
                putLong(KEY_LAST, state.lastGood ?: 0)
                putBoolean(KEY_PROBLEM, state.problem != null)
            }

        private const val KEY_ON = "on"
        private const val KEY_LAST = "last"
        private const val KEY_PROBLEM = "problem"
    }
}
