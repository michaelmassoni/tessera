package io.github.michaelmassoni.tessera.wallet

import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import io.github.michaelmassoni.tessera.core.settings.InfoSetting
import io.github.michaelmassoni.tessera.core.settings.LauncherIcon
import io.github.michaelmassoni.tessera.core.settings.SettingsCategory
import io.github.michaelmassoni.tessera.core.settings.SwitchSetting
import io.github.michaelmassoni.tessera.core.settings.TesseraSettingsActivity
import io.github.michaelmassoni.tessera.wallet.data.Display
import io.github.michaelmassoni.tessera.wallet.engine.Cards
import io.github.michaelmassoni.tessera.wallet.engine.Catima
import io.github.michaelmassoni.tessera.wallet.engine.Imported
import io.github.michaelmassoni.tessera.wallet.ui.fieldName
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
        val display = remember { Display(this) }
        var brighten by remember { mutableStateOf(display.brighten) }
        return listOf(
            SettingsCategory(
                key = "display",
                title = stringResource(R.string.settings_display),
                icon = R.drawable.ic_brightness_high,
                summary = stringResource(if (brighten) R.string.settings_brighten_on else R.string.settings_brighten_off),
            ) {
                SwitchSetting(
                    title = stringResource(R.string.settings_brighten),
                    summary = stringResource(R.string.settings_brighten_summary),
                    checked = brighten,
                    onCheckedChange = {
                        brighten = it
                        display.brighten = it
                    },
                )
                // Android 12+ sends web links to the browser until the app is allowed to open them.
                InfoSetting(
                    title = stringResource(R.string.settings_links),
                    summary = stringResource(R.string.settings_links_summary),
                    onClick = {
                        startActivity(
                            Intent(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, "package:$packageName".toUri()),
                        )
                    },
                )
            },
        )
    }

    override val importExport: @Composable ColumnScope.() -> Unit = {
        val context = this@SettingsActivity
        val scope = rememberCoroutineScope()
        val res = LocalResources.current
        // Catima's export has no column for a pass's details: they go into the note, in this language.
        val labels =
            io.github.michaelmassoni.tessera.wallet.engine.Field.entries
                .associateWith { fieldName(it) }

        fun say(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()

        val importer =
            rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                uri ?: return@rememberLauncherForActivityResult
                scope.launch {
                    val result =
                        withContext(Dispatchers.IO) {
                            runCatching { contentResolver.openInputStream(uri)?.use { Catima.importFile(it.readBytes()) } }.getOrNull()
                        }
                    when (result) {
                        null, Imported.Unreadable -> {
                            say(getString(R.string.import_failed))
                        }

                        Imported.Encrypted -> {
                            say(getString(R.string.import_encrypted))
                        }

                        is Imported.Cards -> {
                            var added = 0
                            val ok =
                                withContext(Dispatchers.IO) {
                                    cards.update { list ->
                                        val (merged, _) = Cards.merge(list, result.cards)
                                        added = merged.size - list.size
                                        merged
                                    }
                                }
                            val skipped = result.cards.size - added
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
        val exporter =
            rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
                uri ?: return@rememberLauncherForActivityResult
                scope.launch {
                    val count =
                        withContext(Dispatchers.IO) {
                            runCatching {
                                val all = Cards.sorted(cards.all())
                                val bytes = Catima.write(all) { d -> d.field?.let { labels.getValue(it) } ?: d.label }
                                contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } ?: error("No output")
                                all.size
                            }.getOrNull()
                        }
                    say(if (count == null) getString(R.string.export_failed) else res.getQuantityString(R.plurals.exported, count, count))
                }
            }

        InfoSetting(
            title = stringResource(R.string.import_cards),
            summary = stringResource(R.string.import_summary),
            onClick = {
                importer.launch(
                    arrayOf(
                        "application/zip",
                        "text/csv",
                        "text/comma-separated-values",
                        "application/vnd.apple.pkpass",
                        "application/vnd.apple.pkpasses",
                        "application/octet-stream",
                    ),
                )
            },
            external = false,
        )
        InfoSetting(
            title = stringResource(R.string.export_cards),
            summary = stringResource(R.string.export_summary),
            onClick = { exporter.launch(getString(R.string.export_file_name)) },
            external = false,
        )
    }
}
