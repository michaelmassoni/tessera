package io.github.michaelmassoni.tessera.core.settings

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.ParcelFileDescriptor
import android.os.Process
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.core.net.toUri
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Why a backup wasn't restored. */
class RestoreRefused(
    val reason: Reason,
) : IOException(reason.name) {
    enum class Reason { NotTessera, OtherApp, NewerVersion, Incomplete }
}

/**
 * This app's data as a backup: its private files and settings, in normal and device-protected
 * storage (Clock keeps alarms there). An app can leave more out with a manifest
 * `<meta-data android:name="io.github.michaelmassoni.tessera.BACKUP_EXCLUDE" android:value="files/forecasts/,…"/>`.
 */
class AppBackup(
    context: Context,
) {
    private val app = context.applicationContext
    private val protected = app.createDeviceProtectedStorageContext()

    private val roots: Map<String, File> =
        mapOf(
            "files" to app.filesDir,
            "prefs" to File(app.dataDir, "shared_prefs"),
            "de_files" to protected.filesDir,
            "de_prefs" to File(protected.dataDir, "shared_prefs"),
        )

    private val exclude: List<String> =
        runCatching {
            app.packageManager
                .getApplicationInfo(app.packageName, PackageManager.GET_META_DATA)
                .metaData
                ?.getString(META_EXCLUDE)
                .orEmpty()
                .split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
        }.getOrDefault(emptyList())

    val label: String get() = app.applicationInfo.loadLabel(app.packageManager).toString()

    private val versionCode: Long get() = app.packageManager.getPackageInfo(app.packageName, 0).longVersionCode

    fun manifest() = BackupManifest(app.packageName, label, versionCode, System.currentTimeMillis())

    private val portable: PortableBackup? get() = app as? PortableBackup

    fun write(out: OutputStream) {
        val hook = portable ?: return BackupArchive.write(out, manifest(), roots, exclude)
        val dir = File(app.cacheDir, PORTABLE_OUT).apply { deleteRecursively() }
        try {
            dir.mkdirs()
            hook.exportPortable(dir)
            BackupArchive.write(out, manifest(), roots + (PORTABLE to dir), exclude)
        } finally {
            dir.deleteRecursively()
        }
    }

    /**
     * Replaces this app's data with [input]'s. Refuses another app's backup, or one from a newer
     * version of this app (its data may not read). The app should restart afterwards.
     */
    fun restore(input: InputStream): BackupManifest {
        val hook = portable
        val dir = File(app.cacheDir, PORTABLE_IN).apply { deleteRecursively() }
        val all = if (hook == null) roots else roots + (PORTABLE to dir)
        return BackupArchive
            .restore(input, all, File(app.cacheDir, "restore"), exclude) { m ->
                if (m.app != app.packageName) throw RestoreRefused(RestoreRefused.Reason.OtherApp)
                if (m.versionCode > versionCode) throw RestoreRefused(RestoreRefused.Reason.NewerVersion)
            }.also {
                try {
                    hook?.importPortable(dir)
                } finally {
                    dir.deleteRecursively()
                }
                File(app.noBackupFilesDir, RESTORED).apply {
                    createNewFile()
                    // It may still be there from an earlier restore; see restoredAt.
                    setLastModified(System.currentTimeMillis())
                }
                // Its first-run setup won't offer to restore again.
                Setup.markRestored(app)
            }
    }

    companion object {
        const val META_EXCLUDE = "io.github.michaelmassoni.tessera.BACKUP_EXCLUDE"
        private const val RESTORED = "tessera-restored"
        private const val PORTABLE = "portable"
        private const val PORTABLE_OUT = "backup-portable"
        private const val PORTABLE_IN = "restore-portable"

        /**
         * True once after a restore (an app that keeps system state, like Clock's alarms, sets it
         * up again from the restored data).
         */
        fun consumeRestored(context: Context): Boolean = File(context.noBackupFilesDir, RESTORED).delete()

        /** When this app's data was last restored, unless [consumeRestored] has cleared that. Files as old or older came with it. */
        fun restoredAt(context: Context): Long? = File(context.noBackupFilesDir, RESTORED).takeIf { it.exists() }?.lastModified()

        /** Restarts the app on its launcher entry, so everything reloads from the restored data. */
        fun relaunch(context: Context) {
            context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
                context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            }
            Process.killProcess(Process.myPid())
        }
    }
}

/** Another installed Tessera app signed like this one: its name and where to reach it. */
data class Peer(
    val packageName: String,
    val label: String,
    val authority: String,
)

/** Backing up and restoring the other Tessera apps through their settings providers. */
class SuiteBackup(
    context: Context,
) {
    private val app = context.applicationContext

    fun peers(): List<Peer> =
        ProviderPeers.find(app).map { info ->
            Peer(info.packageName, info.loadLabel(app.packageManager).toString(), info.authority)
        }

    /**
     * Every installed Tessera app, this one included, with why it can't be backed up if it can't.
     * Asks each one, which starts it if it isn't running: call off the main thread.
     */
    fun candidates(icons: Boolean = true): List<BackupCandidate> {
        val pm = app.packageManager

        fun candidate(
            info: ApplicationInfo,
            own: Boolean,
            problem: BackupCandidate.Problem?,
        ) = BackupCandidate(
            info.packageName,
            info.loadLabel(pm).toString(),
            if (icons) icon(info) else null,
            own,
            problem,
        )
        return listOf(candidate(app.applicationInfo, own = true, problem = null)) +
            ProviderPeers.installed(app).map { info ->
                val problem =
                    when {
                        !ProviderPeers.trusted(app, info) -> BackupCandidate.Problem.OtherSignature
                        !canBackUp(info.authority) -> BackupCandidate.Problem.TooOld
                        else -> null
                    }
                candidate(info.applicationInfo, own = false, problem)
            }
    }

    /**
     * Whether the app at [authority] knows about backups: one from before them doesn't know the
     * status call either, and answers it with nothing. If asking fails, the backup itself will tell.
     */
    private fun canBackUp(authority: String): Boolean =
        runCatching {
            app.contentResolver.acquireUnstableContentProviderClient(authority)?.use {
                it.call(SharedSettingsProvider.METHOD_RESTORE_STATUS, null, null) != null
            }
        }.getOrNull() ?: true

    /** The icon on the home screen (the person picks its style), not the manifest's own. */
    private fun icon(info: ApplicationInfo): ImageBitmap? =
        runCatching {
            val pm = app.packageManager
            val entry = pm.getLaunchIntentForPackage(info.packageName)?.component
            val drawable = if (entry != null) pm.getActivityIcon(entry) else pm.getApplicationIcon(info)
            val size = (ICON_DP * app.resources.displayMetrics.density).toInt()
            drawable.toBitmap(size, size).asImageBitmap()
        }.getOrNull()

    /** Streams [peer]'s backup into [out]. */
    fun backUp(
        peer: Peer,
        out: OutputStream,
    ) {
        val fd =
            app.contentResolver.openFileDescriptor("content://${peer.authority}/backup".toUri(), "r")
                ?: throw IOException("No backup from ${peer.packageName}")
        ParcelFileDescriptor.AutoCloseInputStream(fd).use { it.copyTo(out) }
    }

    /**
     * Sends [input] (an app backup) to [peer] to restore. One that's cut off ends in an error, so the
     * peer refuses it, also a version that can't see that itself. @return whether it was restored.
     */
    fun restore(
        peer: Peer,
        input: InputStream,
    ): Boolean {
        // Held throughout, so Android doesn't freeze the peer as an idle app in the middle of it.
        // Unstable: if the peer dies, this app isn't taken down with it.
        val client = app.contentResolver.acquireUnstableContentProviderClient(peer.authority) ?: return false
        return client.use {
            val fd = client.openFile("content://${peer.authority}/restore".toUri(), "w") ?: return false
            // A peer that stops reading early has refused, or (older versions) needs no more: ask it.
            runCatching { fd.send { WholeZipInput(input).copyTo(it) } }
                .onFailure { Log.w(TAG, "Sending ${peer.packageName} its backup failed", it) }
            // The peer reports once it has unpacked everything, then restarts itself.
            awaitRestore({
                client.call(SharedSettingsProvider.METHOD_RESTORE_STATUS, null, null)?.getString(SharedSettingsProvider.KEY_STATUS)
            })
        }
    }

    private companion object {
        const val TAG = "TesseraBackup"
        const val ICON_DP = 40
    }
}

/**
 * Writes to this pipe with [write] and closes it. If that fails the reader gets an error instead of
 * what looks like the end of a whole file, and the exception goes on to the caller.
 */
internal fun ParcelFileDescriptor.send(write: (OutputStream) -> Unit) {
    try {
        write(FileOutputStream(fileDescriptor))
    } catch (e: Throwable) {
        val _ = runCatching { closeWithError(e.message ?: e.javaClass.simpleName) }
        throw e
    }
    close()
}

private const val STATUS_WAIT_MS = 250L
private const val STATUS_UNKNOWN_MS = 10_000L
private const val STATUS_RUNNING_MS = 15 * 60_000L

/**
 * Waits until a peer has restored its backup, asking for its [status]: up to a quarter of an hour
 * while it says it's still running, but only ten seconds in all without an answer (its process was
 * killed, and with it the restore). @return whether it was restored.
 */
internal fun awaitRestore(
    status: () -> String?,
    sleep: (Long) -> Unit = Thread::sleep,
): Boolean {
    var running = 0L
    var unknown = 0L
    while (running < STATUS_RUNNING_MS && unknown < STATUS_UNKNOWN_MS) {
        when (status()) {
            SharedSettingsProvider.STATUS_DONE -> return true
            SharedSettingsProvider.STATUS_FAILED -> return false
            SharedSettingsProvider.STATUS_RUNNING -> running += STATUS_WAIT_MS
            else -> unknown += STATUS_WAIT_MS
        }
        sleep(STATUS_WAIT_MS)
    }
    return false
}
