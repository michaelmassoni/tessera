package io.github.michaelmassoni.tessera.messages

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.core.settings.InfoSetting
import io.github.michaelmassoni.tessera.core.settings.LauncherIcon
import io.github.michaelmassoni.tessera.core.settings.SettingsCategory
import io.github.michaelmassoni.tessera.core.settings.SettingsGroup
import io.github.michaelmassoni.tessera.core.settings.SwitchSetting
import io.github.michaelmassoni.tessera.core.settings.TesseraSettingsActivity
import io.github.michaelmassoni.tessera.messages.data.BackupJobs
import io.github.michaelmassoni.tessera.messages.data.MessagesPrefs
import java.text.NumberFormat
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

    // Export and import of every message (docs/messages.md); the work runs in BackupJobs.
    override val importExport: @Composable ColumnScope.() -> Unit = {
        val progress by BackupJobs.progress.collectAsState()
        val export =
            rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/xml")) { uri ->
                if (uri != null) BackupJobs.export(this@SettingsActivity, uri)
            }
        val import =
            rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null) BackupJobs.import(this@SettingsActivity, uri)
            }
        SettingsGroup {
            InfoSetting(
                title = stringResource(R.string.settings_export_messages),
                summary = stringResource(R.string.settings_export_messages_summary),
                onClick = { if (progress == null) export.launch("messages-${LocalDate.now()}.xml") },
                external = false,
            )
            InfoSetting(
                title = stringResource(R.string.settings_import_messages),
                summary = stringResource(R.string.settings_import_messages_summary),
                onClick = { if (progress == null) import.launch(arrayOf("text/xml", "application/xml", "application/octet-stream")) },
                external = false,
            )
        }
        progress?.let { BackupProgress(it) }
    }

    @Composable
    override fun categories(): List<SettingsCategory> {
        val prefs = remember { MessagesPrefs(this) }
        var reports by remember { mutableStateOf(prefs.deliveryReports) }
        var reactions by remember { mutableStateOf(prefs.iphoneReactions) }
        return listOf(
            SettingsCategory(
                key = "sending",
                title = stringResource(R.string.settings_sending),
                icon = DesignR.drawable.ic_send,
                summary = stringResource(R.string.settings_delivery_reports),
            ) {
                SettingsGroup {
                    SwitchSetting(
                        title = stringResource(R.string.settings_delivery_reports),
                        checked = reports,
                        onCheckedChange = {
                            prefs.deliveryReports = it
                            reports = it
                        },
                        summary = stringResource(R.string.settings_delivery_reports_summary),
                    )
                }
            },
            SettingsCategory(
                key = "conversations",
                title = stringResource(R.string.settings_conversations),
                icon = DesignR.drawable.ic_chat,
                summary = stringResource(R.string.settings_iphone_reactions),
            ) {
                SettingsGroup {
                    SwitchSetting(
                        title = stringResource(R.string.settings_iphone_reactions),
                        checked = reactions,
                        onCheckedChange = {
                            prefs.iphoneReactions = it
                            reactions = it
                        },
                        summary = stringResource(R.string.settings_iphone_reactions_summary),
                    )
                }
            },
        )
    }
}

/** "Exporting 1,200 of 5,000" and a bar, while an export or import runs. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BackupProgress(progress: BackupJobs.Progress) {
    val format = remember { NumberFormat.getIntegerInstance() }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(
            when {
                progress.total == 0 -> {
                    stringResource(if (progress.exporting) R.string.exporting else R.string.importing)
                }

                else -> {
                    stringResource(
                        if (progress.exporting) R.string.exporting_progress else R.string.importing_progress,
                        format.format(progress.done),
                        format.format(progress.total),
                    )
                }
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (progress.total == 0) {
            LinearWavyProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
        } else {
            LinearWavyProgressIndicator(
                progress = { progress.done.toFloat() / progress.total },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
        }
    }
}
