package io.github.michaelmassoni.tessera.wallet

import android.content.Intent
import android.content.pm.verify.domain.DomainVerificationManager
import android.content.pm.verify.domain.DomainVerificationUserState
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
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.michaelmassoni.tessera.core.settings.InfoSetting
import io.github.michaelmassoni.tessera.core.settings.LauncherIcon
import io.github.michaelmassoni.tessera.core.settings.SettingsCategory
import io.github.michaelmassoni.tessera.core.settings.SettingsGroup
import io.github.michaelmassoni.tessera.core.settings.SwitchSetting
import io.github.michaelmassoni.tessera.core.settings.TesseraSettingsActivity
import io.github.michaelmassoni.tessera.wallet.data.CardImages
import io.github.michaelmassoni.tessera.wallet.data.Display
import io.github.michaelmassoni.tessera.wallet.engine.Cards
import io.github.michaelmassoni.tessera.wallet.engine.Catima
import io.github.michaelmassoni.tessera.wallet.engine.Imported
import io.github.michaelmassoni.tessera.wallet.ui.fieldName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsActivity : TesseraSettingsActivity() {
    private companion object {
        const val WALLET_HOST = "pay.google.com"
        const val GOOGLE_WALLET = "com.google.android.apps.walletnfcrel"
    }

    override val launcherIcon =
        LauncherIcon.of(
            glyph = R.drawable.ic_launcher_foreground,
            colourBackground = R.color.ic_launcher_background,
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
                SettingsGroup {
                    SwitchSetting(
                        title = stringResource(R.string.settings_brighten),
                        summary = stringResource(R.string.settings_brighten_summary),
                        checked = brighten,
                        onCheckedChange = {
                            brighten = it
                            display.brighten = it
                        },
                    )
                    // Android sends pay.google.com links to Google Wallet, which is verified for them, or to the
                    // browser; Wallet opens them only once allowed in Open by default (docs/wallet.md).
                    var linksOn by remember { mutableStateOf(opensWalletLinks()) }
                    // Back from Android's settings, where it may have changed.
                    LifecycleResumeEffect(Unit) {
                        linksOn = opensWalletLinks()
                        onPauseOrDispose {}
                    }
                    InfoSetting(
                        title = stringResource(R.string.settings_links),
                        summary = stringResource(if (linksOn) R.string.settings_links_on else R.string.settings_links_summary),
                        onClick = { openByDefault(packageName) },
                    )
                    if (!linksOn) {
                        InfoSetting(
                            title = stringResource(R.string.settings_google_wallet_links),
                            summary = stringResource(R.string.settings_google_wallet_links_summary),
                            onClick = { openByDefault(GOOGLE_WALLET) },
                        )
                    }
                }
            },
        )
    }

    /** Whether Android lets Wallet open pay.google.com links (the user added them, or no app is verified). */
    private fun opensWalletLinks(): Boolean =
        runCatching {
            val state = getSystemService(DomainVerificationManager::class.java).getDomainVerificationUserState(packageName)
            state?.isLinkHandlingAllowed == true &&
                state.hostToStateMap[WALLET_HOST].let {
                    it == DomainVerificationUserState.DOMAIN_STATE_SELECTED ||
                        it == DomainVerificationUserState.DOMAIN_STATE_VERIFIED
                }
        }.getOrDefault(false)

    /** An app's Open by default page; its general app info if Android has no such page for it. */
    private fun openByDefault(pkg: String) {
        val uri = "package:$pkg".toUri()
        val _ =
            runCatching { startActivity(Intent(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, uri)) }
                .recoverCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri)) }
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
                                    val images = CardImages(context)
                                    cards.update { list ->
                                        // Pictures saved only for the cards not already here.
                                        val fresh = result.cards.filterNot { c -> list.any { it.sameAs(c) } }
                                        val (merged, _) = Cards.merge(list, images.attach(fresh, result.pictures))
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
                                val images = CardImages(context)
                                val bytes =
                                    Catima.write(
                                        all,
                                        detailLabel = { d -> d.field?.let { labels.getValue(it) } ?: d.label },
                                        pictures = images::pictures,
                                    )
                                contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } ?: error("No output")
                                all.size
                            }.getOrNull()
                        }
                    say(if (count == null) getString(R.string.export_failed) else res.getQuantityString(R.plurals.exported, count, count))
                }
            }

        SettingsGroup {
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
}
