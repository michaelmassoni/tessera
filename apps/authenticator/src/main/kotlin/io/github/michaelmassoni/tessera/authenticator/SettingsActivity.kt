package io.github.michaelmassoni.tessera.authenticator

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.authenticator.data.LockAfter
import io.github.michaelmassoni.tessera.authenticator.data.Security
import io.github.michaelmassoni.tessera.authenticator.data.Unlock
import io.github.michaelmassoni.tessera.authenticator.engine.Accounts
import io.github.michaelmassoni.tessera.authenticator.engine.Imported
import io.github.michaelmassoni.tessera.authenticator.engine.Imports
import io.github.michaelmassoni.tessera.authenticator.engine.OtpUri
import io.github.michaelmassoni.tessera.authenticator.engine.Source
import io.github.michaelmassoni.tessera.core.design.TesseraPasswordField
import io.github.michaelmassoni.tessera.core.settings.ChoiceSetting
import io.github.michaelmassoni.tessera.core.settings.InfoSetting
import io.github.michaelmassoni.tessera.core.settings.LauncherIcon
import io.github.michaelmassoni.tessera.core.settings.SettingsCategory
import io.github.michaelmassoni.tessera.core.settings.SwitchSetting
import io.github.michaelmassoni.tessera.core.settings.TesseraSettingsActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsActivity : TesseraSettingsActivity() {
    override val launcherIcon =
        LauncherIcon.of(
            glyph = R.drawable.ic_launcher_foreground,
            defaultBackground = R.color.ic_launcher_background,
            lightBackground = R.color.ic_launcher_light_background,
            lightForeground = R.color.ic_launcher_light_foreground,
            darkBackground = R.color.ic_launcher_dark_background,
            darkForeground = R.color.ic_launcher_dark_foreground,
        )

    @Composable
    override fun categories(): List<SettingsCategory> {
        val security = remember { Security(this) }
        var lock by remember { mutableStateOf(security.lock) }
        var lockAfter by remember { mutableStateOf(security.lockAfter) }
        var screenshots by remember { mutableStateOf(security.allowScreenshots) }
        val canLock = remember { security.canLock() }
        return listOf(
            SettingsCategory(
                key = "security",
                title = stringResource(R.string.settings_security),
                icon = R.drawable.ic_lock,
                summary = stringResource(if (lock) R.string.settings_security_on else R.string.settings_security_off),
            ) {
                SwitchSetting(
                    title = stringResource(R.string.settings_lock),
                    summary = stringResource(if (canLock) R.string.settings_lock_summary else R.string.settings_lock_unavailable),
                    checked = lock,
                    onCheckedChange = { on ->
                        if (!canLock) return@SwitchSetting
                        // Turning it on proves the prompt works; turning it off needs the unlock too.
                        Unlock.prompt(this@SettingsActivity, onUnlocked = {
                            lock = on
                            security.lock = on
                        })
                    },
                )
                if (lock) {
                    ChoiceSetting(
                        title = stringResource(R.string.settings_lock_after),
                        options = LockAfter.entries,
                        selected = lockAfter,
                        label = {
                            stringResource(
                                when (it) {
                                    LockAfter.Immediately -> R.string.lock_immediately
                                    LockAfter.OneMinute -> R.string.lock_one_minute
                                    LockAfter.FiveMinutes -> R.string.lock_five_minutes
                                },
                            )
                        },
                        onSelect = {
                            lockAfter = it
                            security.lockAfter = it
                        },
                    )
                }
                SwitchSetting(
                    title = stringResource(R.string.settings_screenshots),
                    summary = stringResource(R.string.settings_screenshots_summary),
                    checked = screenshots,
                    onCheckedChange = {
                        screenshots = it
                        security.allowScreenshots = it
                    },
                )
            },
        )
    }

    override val importExport: @Composable ColumnScope.() -> Unit = {
        val context = this@SettingsActivity
        val scope = rememberCoroutineScope()
        val res = LocalResources.current
        var pending by remember { mutableStateOf<Pair<String, Source>?>(null) }
        var wrong by rememberSaveable { mutableStateOf(false) }
        var warnExport by rememberSaveable { mutableStateOf(false) }
        // Opening an encrypted export takes a moment (scrypt, PBKDF2).
        var busy by remember { mutableStateOf(false) }

        fun say(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()

        fun finish(
            text: String,
            password: String?,
        ) {
            if (busy) return
            busy = true
            scope.launch {
                val result = withContext(Dispatchers.Default) { runCatching { Imports.read(text, password) }.getOrNull() }
                busy = false
                when (result) {
                    null -> {
                        say(getString(R.string.import_failed))
                    }

                    is Imported.NeedsPassword -> {
                        pending = text to result.source
                        wrong = false
                    }

                    is Imported.WrongPassword -> {
                        pending = text to result.source
                        wrong = true
                    }

                    Imported.Unreadable.BitwardenEncrypted -> {
                        say(getString(R.string.import_bitwarden_encrypted))
                    }

                    Imported.Unreadable.AegisNoPassword -> {
                        say(getString(R.string.import_aegis_no_password))
                    }

                    Imported.Nothing -> {
                        say(getString(R.string.import_nothing))
                    }

                    is Imported.Accounts -> {
                        pending = null
                        var skipped = 0
                        val ok =
                            withContext(Dispatchers.IO) {
                                vault.update { list ->
                                    val (merged, dupes) = Accounts.merge(list, result.accounts)
                                    skipped = dupes
                                    merged
                                }
                            }
                        val added = result.accounts.size - skipped
                        say(
                            when {
                                !ok -> getString(R.string.save_failed)
                                added == 0 && skipped > 0 -> getString(R.string.already_added)
                                added == 0 -> getString(R.string.import_nothing)
                                skipped > 0 -> res.getQuantityString(R.plurals.imported_skipped, skipped, added, skipped)
                                else -> res.getQuantityString(R.plurals.imported, added, added)
                            },
                        )
                    }
                }
            }
        }

        val importer =
            rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                uri ?: return@rememberLauncherForActivityResult
                scope.launch {
                    val text =
                        withContext(Dispatchers.IO) {
                            runCatching { contentResolver.openInputStream(uri)?.use { String(it.readBytes()) } }.getOrNull()
                        }
                    if (text == null) say(getString(R.string.import_failed)) else finish(text, null)
                }
            }
        val exporter =
            rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
                uri ?: return@rememberLauncherForActivityResult
                scope.launch {
                    val count =
                        withContext(Dispatchers.IO) {
                            runCatching {
                                val accounts = Accounts.sorted(vault.accounts())
                                contentResolver.openOutputStream(uri, "wt")?.use { out ->
                                    out.write(accounts.joinToString("\n", postfix = "\n") { OtpUri.format(it) }.toByteArray())
                                }
                                accounts.size
                            }.getOrNull()
                        }
                    say(if (count == null) getString(R.string.export_failed) else res.getQuantityString(R.plurals.exported, count, count))
                }
            }

        InfoSetting(
            title = stringResource(R.string.import_accounts),
            summary = stringResource(R.string.import_summary),
            onClick = { importer.launch(arrayOf("application/json", "text/*", "application/octet-stream")) },
            external = false,
        )
        InfoSetting(
            title = stringResource(R.string.export_accounts),
            summary = stringResource(R.string.export_summary),
            onClick = { warnExport = true },
            external = false,
        )
        Text(
            stringResource(R.string.backup_warning),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )

        if (warnExport) {
            AlertDialog(
                onDismissRequest = { warnExport = false },
                title = { Text(stringResource(R.string.export_warning_title)) },
                text = { Text(stringResource(R.string.export_warning_text)) },
                confirmButton = {
                    TextButton(onClick = {
                        warnExport = false
                        Unlock.thenRun(context) { exporter.launch(getString(R.string.export_file_name)) }
                    }) { Text(stringResource(R.string.export)) }
                },
                dismissButton = { TextButton(onClick = { warnExport = false }) { Text(stringResource(R.string.cancel)) } },
            )
        }
        pending?.let { (text, source) ->
            var password by remember(text) { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { pending = null },
                title = { Text(stringResource(R.string.import_password_title, sourceName(source))) },
                text = {
                    TesseraPasswordField(
                        value = password,
                        onValueChange = {
                            password = it
                            wrong = false
                        },
                        label = stringResource(R.string.password),
                        isError = wrong,
                        supportingText =
                            if (wrong) {
                                stringResource(
                                    R.string.wrong_password,
                                )
                            } else {
                                stringResource(R.string.import_password_text)
                            },
                        onDone = { finish(text, password) },
                    )
                },
                confirmButton = {
                    TextButton(onClick = { finish(text, password) }, enabled = password.isNotEmpty() && !busy) {
                        if (busy) {
                            CircularProgressIndicator(
                                Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Text(stringResource(R.string.import_accounts))
                        }
                    }
                },
                dismissButton = { TextButton(onClick = { pending = null }) { Text(stringResource(R.string.cancel)) } },
            )
        }
    }

    @Composable
    private fun sourceName(source: Source): String =
        stringResource(
            when (source) {
                Source.Aegis -> R.string.source_aegis
                Source.TwoFas -> R.string.source_2fas
                Source.AndOtp -> R.string.source_andotp
                Source.Bitwarden -> R.string.source_bitwarden
                Source.FreeOtp -> R.string.source_freeotp
                Source.Links -> R.string.source_links
            },
        )
}
