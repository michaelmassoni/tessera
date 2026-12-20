package io.github.michaelmassoni.tessera.messages.data

import android.content.Context
import android.content.OperationApplicationException
import android.net.Uri
import android.os.RemoteException
import android.util.Log
import android.widget.Toast
import io.github.michaelmassoni.tessera.messages.R
import io.github.michaelmassoni.tessera.messages.engine.SmsBackupXml
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParserException
import java.io.IOException

/**
 * Runs an export or import of messages in the app's process, not the screen's, so turning the
 * phone or leaving Settings doesn't stop it. One at a time.
 */
object BackupJobs {
    data class Progress(
        val exporting: Boolean,
        val done: Int,
        val total: Int,
    )

    private val running = MutableStateFlow<Progress?>(null)

    /** The job under way, or null. */
    val progress: StateFlow<Progress?> = running

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun export(
        context: Context,
        uri: Uri,
    ) = start(context, exporting = true) { app ->
        val written =
            app.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                MessageBackup(app).export(out) { done, total -> running.value = Progress(true, done, total) }
            } ?: throw IOException("Can't write $uri")
        app.resources.getQuantityString(R.plurals.messages_exported, written, written)
    }

    fun import(
        context: Context,
        uri: Uri,
    ) = start(context, exporting = false) { app ->
        if (!app.isDefaultSmsApp()) return@start app.getString(R.string.import_needs_default)
        val result =
            app.contentResolver.openInputStream(uri)?.use { input ->
                MessageBackup(app).import(input) { done, total -> running.value = Progress(false, done, total) }
            } ?: throw IOException("Can't read $uri")
        val added = app.resources.getQuantityString(R.plurals.messages_imported, result.added, result.added)
        if (result.skipped ==
            0
        ) {
            added
        } else {
            app.resources.getQuantityString(R.plurals.messages_imported_skipped, result.skipped, added, result.skipped)
        }
    }

    private fun start(
        context: Context,
        exporting: Boolean,
        work: (Context) -> String,
    ) {
        val app = context.applicationContext
        if (running.value != null) return
        running.value = Progress(exporting, 0, 0)
        scope.launch {
            val message =
                try {
                    work(app)
                } catch (e: SmsBackupXml.NotABackup) {
                    Log.w(TAG, "Not a backup", e)
                    app.getString(R.string.not_a_backup)
                } catch (e: XmlPullParserException) {
                    Log.w(TAG, "Unreadable backup", e)
                    app.getString(R.string.not_a_backup)
                } catch (e: IOException) {
                    Log.w(TAG, "Backup failed", e)
                    app.getString(if (exporting) R.string.export_failed else R.string.import_failed)
                } catch (e: IllegalArgumentException) {
                    Log.w(TAG, "Backup failed", e)
                    app.getString(if (exporting) R.string.export_failed else R.string.import_failed)
                } catch (e: OperationApplicationException) {
                    Log.w(TAG, "Import failed", e)
                    app.getString(R.string.import_failed)
                } catch (e: RemoteException) {
                    Log.w(TAG, "Backup failed", e)
                    app.getString(if (exporting) R.string.export_failed else R.string.import_failed)
                } catch (e: SecurityException) {
                    Log.w(TAG, "Backup refused", e)
                    app.getString(if (exporting) R.string.export_failed else R.string.import_failed)
                } finally {
                    running.value = null
                }
            withContext(Dispatchers.Main) { Toast.makeText(app, message, Toast.LENGTH_LONG).show() }
        }
    }

    private const val TAG = "BackupJobs"
}
