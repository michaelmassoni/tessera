package io.github.michaelmassoni.tessera.core.settings

import android.content.Context
import android.net.Uri
import android.text.format.DateFormat
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** A backup chosen to restore, waiting for the user to confirm. */
sealed interface PendingRestore {
    val uri: Uri
    val created: Long

    /** Opens it, if it's encrypted. */
    val password: String?

    data class One(
        override val uri: Uri,
        override val created: Long,
        val label: String,
        override val password: String? = null,
    ) : PendingRestore

    data class All(
        override val uri: Uri,
        override val created: Long,
        val labels: List<String>,
        override val password: String? = null,
    ) : PendingRestore
}

/** The backup is encrypted: it needs its password. */
class PasswordNeededException : IOException("Encrypted backup")

/** What became of one app in a suite backup. */
internal data class AppResult(
    val packageName: String,
    val label: String,
    val outcome: Outcome,
    /** It failed because it can't be backed up from here at all ([BackupCandidate.problem]). */
    val unreachable: Boolean = false,
) {
    enum class Outcome { BackedUp, Failed, LeftOut }

    companion object {
        /** What became of [apps] when the ones in [off] weren't wanted and the ones in [written] are in the file. */
        fun of(
            apps: List<BackupCandidate>,
            off: Set<String>,
            written: List<String>,
        ): List<AppResult> =
            apps.map { app ->
                val outcome =
                    when (app.packageName) {
                        in written -> Outcome.BackedUp
                        in off -> Outcome.LeftOut
                        else -> Outcome.Failed
                    }
                AppResult(app.packageName, app.label, outcome, unreachable = app.problem != null)
            }
    }
}

/** The backup and restore work behind the settings screen's Backup section. Call off the main thread. */
internal class BackupFlows(
    private val context: Context,
) {
    private val own = AppBackup(context)
    private val suite = SuiteBackup(context)
    private val resolver = context.contentResolver

    /** A file name like "Tessera Notes 2026-11-22.zip". */
    fun fileName(all: Boolean): String {
        val date = DateFormat.format("yyyy-MM-dd", System.currentTimeMillis())
        return if (all) "Tessera $date.zip" else "Tessera ${own.label} $date.zip"
    }

    suspend fun backUp(uri: Uri): Boolean =
        withContext(Dispatchers.IO) {
            runCatching { resolver.openOutputStream(uri, "wt")!!.use(own::write) }.isSuccess
        }

    /** The installed Tessera apps, to choose from before [backUpAll]. */
    suspend fun candidates(): List<BackupCandidate> = withContext(Dispatchers.IO) { suite.candidates() }

    /**
     * Backs up every app that can be, except those in [off].
     * @return what became of each app (this one first), or null if the file couldn't be written.
     */
    suspend fun backUpAll(
        uri: Uri,
        off: Set<String>,
    ): List<AppResult>? =
        withContext(Dispatchers.IO) {
            runCatching {
                resolver.openOutputStream(uri, "wt")!!.use { writeAll(it, off, SUITE_OUT) }
            }.getOrNull()
        }

    /** Writes every app that can be backed up, except those in [off], to [out]. Blocks. [temp] names a file in the cache. */
    fun writeAll(
        out: OutputStream,
        off: Set<String>,
        temp: String,
    ): List<AppResult> {
        val choice = BackupChoice.of(suite.candidates(icons = false), off)
        val peers = suite.peers().associateBy { it.packageName }
        val written =
            BackupArchive.writeSuite(
                out,
                BackupManifest(BackupArchive.SUITE, "Tessera", 0, System.currentTimeMillis()),
                File(context.cacheDir, temp),
                choice.chosen.map { app ->
                    app.packageName to { o: OutputStream ->
                        if (app.own) own.write(o) else suite.backUp(peers.getValue(app.packageName), o)
                    }
                },
            )
        return AppResult.of(choice.apps, off, written)
    }

    /**
     * What [uri] holds, decrypted if it's encrypted.
     * @throws PasswordNeededException without a [password] for one that is, WrongPasswordException with another one.
     */
    private fun open(
        uri: Uri,
        password: String?,
    ): InputStream {
        val encrypted = resolver.openInputStream(uri)!!.use(EncryptedBackup::isEncrypted)
        if (encrypted && password == null) throw PasswordNeededException()
        val input = resolver.openInputStream(uri)!!
        if (!encrypted) return input
        try {
            return EncryptedBackup.input(input, password!!)
        } catch (e: IOException) {
            input.close()
            throw e
        }
    }

    /** Reads what [uri] holds, to ask before restoring. Throws [RestoreRefused] for a file that isn't a backup. */
    suspend fun inspect(
        uri: Uri,
        password: String? = null,
    ): PendingRestore =
        withContext(Dispatchers.IO) {
            val manifest =
                open(uri, password).use(BackupArchive::manifest) ?: throw RestoreRefused(RestoreRefused.Reason.NotTessera)
            if (manifest.app != BackupArchive.SUITE) return@withContext PendingRestore.One(uri, manifest.created, manifest.label, password)
            val installed = (listOf(context.packageName to own.label) + suite.peers().map { it.packageName to it.label }).toMap()
            val labels = mutableListOf<String>()
            open(uri, password).use { input ->
                BackupArchive.readSuite(input) { pkg, _ -> installed[pkg]?.let(labels::add) }
            }
            PendingRestore.All(uri, manifest.created, labels, password)
        }

    /** Restores this app from a single-app backup. The caller relaunches the app. */
    suspend fun restore(pending: PendingRestore.One): BackupManifest =
        withContext(Dispatchers.IO) { open(pending.uri, pending.password).use(own::restore) }

    /**
     * Restores every installed app in a suite backup: the others first (each restarts itself),
     * then this one. @return how many were restored and whether this app was among them.
     */
    suspend fun restoreAll(pending: PendingRestore.All): Pair<Int, Boolean> =
        withContext(Dispatchers.IO) {
            val peers = suite.peers().associateBy { it.packageName }
            var count = 0
            // This app's own backup, kept until the others are done: restoring this app restarts it.
            val mine = File(context.cacheDir, SUITE_IN)
            var kept = false
            try {
                open(pending.uri, pending.password).use { input ->
                    BackupArchive.readSuite(input) { pkg, entry ->
                        when {
                            pkg == context.packageName -> {
                                kept = runCatching { mine.outputStream().use { entry.copyTo(it) } }.isSuccess
                            }

                            peers[pkg] != null -> {
                                if (runCatching { suite.restore(peers.getValue(pkg), entry) }.getOrDefault(false)) count++
                            }
                        }
                    }
                }
                val self = kept && runCatching { mine.inputStream().use(own::restore) }.isSuccess
                (count + if (self) 1 else 0) to self
            } finally {
                mine.delete()
            }
        }

    /** A refusal as a message. */
    fun message(e: Throwable): String =
        when ((e as? RestoreRefused)?.reason) {
            RestoreRefused.Reason.NotTessera -> context.getString(R.string.restore_not_tessera)
            RestoreRefused.Reason.OtherApp -> context.getString(R.string.restore_other_app)
            RestoreRefused.Reason.NewerVersion -> context.getString(R.string.restore_newer)
            RestoreRefused.Reason.Incomplete -> context.getString(R.string.restore_incomplete)
            null -> context.getString(R.string.restore_failed)
        }

    private companion object {
        const val SUITE_OUT = "suite-out.zip"
        const val SUITE_IN = "suite-in.zip"
    }
}

/** Asks before replacing data with a backup. */
@Composable
internal fun RestoreDialog(
    pending: PendingRestore,
    appLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val date = DateFormat.getMediumDateFormat(androidx.compose.ui.platform.LocalContext.current).format(java.util.Date(pending.created))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when (pending) {
                    is PendingRestore.One -> stringResource(R.string.restore_title, appLabel)
                    is PendingRestore.All -> stringResource(R.string.restore_all_title)
                },
            )
        },
        text = {
            Text(
                when (pending) {
                    is PendingRestore.One -> stringResource(R.string.restore_text, appLabel, date)
                    is PendingRestore.All -> stringResource(R.string.restore_all_text, date, pending.labels.joinToString(", "))
                },
            )
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.restore_action)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.restore_cancel)) } },
    )
}

/** Shown while a backup or restore runs: it can take a few seconds with many apps or photos. */
@Composable
internal fun WorkingDialog() {
    AlertDialog(
        onDismissRequest = {},
        text = {
            androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                androidx.compose.material3.CircularProgressIndicator()
                Text(
                    stringResource(R.string.backup_working),
                    modifier =
                        androidx.compose.ui.Modifier
                            .padding(start = 16.dp),
                )
            }
        },
        confirmButton = {},
    )
}
