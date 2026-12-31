package io.github.michaelmassoni.tessera.notes

import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import io.github.michaelmassoni.tessera.core.dav.DavAccount
import io.github.michaelmassoni.tessera.core.dav.SignInDialog
import io.github.michaelmassoni.tessera.core.dav.SyncInterval
import io.github.michaelmassoni.tessera.core.dav.SyncPrefs
import io.github.michaelmassoni.tessera.core.dav.SyncSettings
import io.github.michaelmassoni.tessera.core.settings.InfoSetting
import io.github.michaelmassoni.tessera.core.settings.LauncherIcon
import io.github.michaelmassoni.tessera.core.settings.SettingsCategory
import io.github.michaelmassoni.tessera.core.settings.SettingsGroup
import io.github.michaelmassoni.tessera.core.settings.SwitchSetting
import io.github.michaelmassoni.tessera.core.settings.TesseraSettingsActivity
import io.github.michaelmassoni.tessera.notes.engine.Backup
import io.github.michaelmassoni.tessera.notes.sync.NotesAccountStore
import io.github.michaelmassoni.tessera.notes.sync.NotesSync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.LocalDate
import io.github.michaelmassoni.tessera.core.design.R as DesignR

class SettingsActivity : TesseraSettingsActivity() {
    override val launcherIcon =
        LauncherIcon.of(
            glyph = R.drawable.ic_launcher_foreground,
            colourBackground = R.color.ic_launcher_background,
            lightBackground = R.color.ic_launcher_light_background,
            lightForeground = R.color.ic_launcher_light_foreground,
            darkBackground = R.color.ic_launcher_dark_background,
            darkForeground = R.color.ic_launcher_dark_foreground,
        )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Opened from system Settings, the notes may not be loaded yet.
        lifecycleScope.launch(Dispatchers.IO) { if (!notes.loaded.value) notes.load() }
    }

    @Composable
    override fun categories(): List<SettingsCategory> {
        var checked by remember { mutableStateOf(checkedLast) }
        val store = remember { NotesAccountStore(this) }
        var account by remember { mutableStateOf(store.account) }
        var prefs by remember { mutableStateOf(SyncPrefs.load(this)) }
        return listOf(
            SettingsCategory(
                key = "editing",
                title = stringResource(R.string.settings_editing),
                icon = DesignR.drawable.ic_edit,
                summary = stringResource(if (checked) R.string.settings_checked_last_on else R.string.settings_checked_last_off),
            ) {
                SettingsGroup {
                    SwitchSetting(
                        title = stringResource(R.string.settings_checked_last),
                        checked = checked,
                        onCheckedChange = {
                            checked = it
                            checkedLast = it
                        },
                    )
                }
            },
            SettingsCategory(
                key = SYNC,
                title = stringResource(R.string.settings_sync),
                icon = DesignR.drawable.ic_sync,
                summary =
                    account?.let { syncSummary(it.username, prefs.interval) } ?: stringResource(R.string.settings_sync_summary_off),
            ) { SettingsGroup { SyncPage(store, account, { account = it }, prefs, { prefs = it }) } },
        )
    }

    /** Sync with a file server (docs/notes.md, Sync), with its dialogs. */
    @Composable
    private fun ColumnScope.SyncPage(
        store: NotesAccountStore,
        account: DavAccount?,
        onAccount: (DavAccount?) -> Unit,
        prefs: SyncPrefs,
        onPrefs: (SyncPrefs) -> Unit,
    ) {
        val context = LocalContext.current
        var signingIn by rememberSaveable { mutableStateOf(false) }
        var signingOut by rememberSaveable { mutableStateOf(false) }
        val work by remember { WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(NotesSync.schedule.soonName) }
            .collectAsStateWithLifecycle(emptyList())
        if (account == null) {
            InfoSetting(
                stringResource(R.string.sync_server),
                stringResource(R.string.settings_sync_off),
                onClick = { signingIn = true },
                external = false,
            )
        } else {
            InfoSetting(
                stringResource(R.string.settings_server),
                stringResource(R.string.settings_server_summary, account.username, account.address, NotesSync.FOLDER),
            )
            SyncSettings(
                prefs = prefs,
                onChange = {
                    onPrefs(it)
                    SyncPrefs.save(context, it)
                    NotesSync.schedule.apply(context)
                },
                // Read again whenever a sync finishes (work changes).
                lastSync = remember(work) { store.lastSync },
                lastProblem = remember(work) { store.lastProblem },
                syncing = work.any { it.state == WorkInfo.State.RUNNING },
                onSyncNow = { NotesSync.schedule.soon(context, delaySeconds = 0) },
                server = account.address,
            )
            InfoSetting(
                stringResource(R.string.sign_out),
                stringResource(R.string.sign_out_summary),
                onClick = { signingOut = true },
                external = false,
            )
        }
        if (signingIn) {
            SignInDialog(
                notFound = stringResource(R.string.problem_no_files),
                signIn = { NotesSync.signIn(context, it.address, it.username, it.password) },
                onDismiss = { signingIn = false },
            ) {
                signingIn = false
                onAccount(store.account)
                NotesSync.start(context)
            }
        }
        if (signingOut) {
            AlertDialog(
                onDismissRequest = { signingOut = false },
                title = { Text(stringResource(R.string.sign_out)) },
                text = { Text(stringResource(R.string.sign_out_text)) },
                confirmButton = {
                    TextButton(onClick = {
                        NotesSync.signOut(context)
                        onAccount(null)
                        signingOut = false
                    }) { Text(stringResource(R.string.sign_out)) }
                },
                dismissButton = { TextButton(onClick = { signingOut = false }) { Text(stringResource(R.string.action_cancel)) } },
            )
        }
    }

    /** "michael · every hour": who syncs and how often, under Sync on the settings list. */
    @Composable
    private fun syncSummary(
        user: String,
        interval: SyncInterval,
    ): String {
        val minutes = interval.minutes.toInt()
        return when {
            interval == SyncInterval.Manual -> stringResource(R.string.settings_sync_summary_manual, user)
            interval == SyncInterval.Day -> stringResource(R.string.settings_sync_summary_day, user)
            minutes < 60 -> pluralStringResource(R.plurals.settings_sync_summary_minutes, minutes, user, minutes)
            else -> pluralStringResource(R.plurals.settings_sync_summary_hours, minutes / 60, user, minutes / 60)
        }
    }

    override val importExport: @Composable ColumnScope.() -> Unit = {
        val scope = rememberCoroutineScope()
        val export =
            rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
                if (uri != null) scope.launch { toast(writeExport(uri)) }
            }
        val import =
            rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null) scope.launch { toast(readImport(uri)) }
            }
        SettingsGroup {
            InfoSetting(
                title = stringResource(R.string.settings_export),
                summary = stringResource(R.string.settings_export_summary),
                onClick = { export.launch("tessera-notes-${LocalDate.now()}.json") },
                external = false,
            )
            InfoSetting(
                title = stringResource(R.string.settings_import),
                summary = stringResource(R.string.settings_import_summary),
                onClick = { import.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                external = false,
            )
        }
    }

    private suspend fun writeExport(uri: android.net.Uri): String =
        withContext(Dispatchers.IO) {
            try {
                val text =
                    Backup.encode(
                        notes.notes.value.values
                            .filterNot { it.isTrashed },
                    )
                contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) } ?: throw IOException()
                getString(R.string.exported)
            } catch (_: IOException) {
                getString(R.string.export_failed)
            }
        }

    private suspend fun readImport(uri: android.net.Uri): String =
        withContext(Dispatchers.IO) {
            try {
                val text = contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } ?: throw IOException()
                val imported = Backup.decode(text, notes::newId)
                notes.saveAll(imported)
                resources.getQuantityString(R.plurals.imported, imported.size, imported.size)
            } catch (_: IOException) {
                getString(R.string.import_failed)
            } catch (_: IllegalArgumentException) {
                getString(R.string.import_failed)
            }
        }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private companion object {
        const val SYNC = "sync"
    }
}
