package io.github.michaelmassoni.tessera.feeds

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import androidx.work.WorkManager
import io.github.michaelmassoni.tessera.core.dav.SyncInterval
import io.github.michaelmassoni.tessera.core.dav.SyncPrefs
import io.github.michaelmassoni.tessera.core.dav.SyncSettings
import io.github.michaelmassoni.tessera.core.settings.ChoiceSetting
import io.github.michaelmassoni.tessera.core.settings.InfoSetting
import io.github.michaelmassoni.tessera.core.settings.LauncherIcon
import io.github.michaelmassoni.tessera.core.settings.RadioSetting
import io.github.michaelmassoni.tessera.core.settings.RadioSettings
import io.github.michaelmassoni.tessera.core.settings.SettingsCategory
import io.github.michaelmassoni.tessera.core.settings.SettingsGroup
import io.github.michaelmassoni.tessera.core.settings.SettingsHeader
import io.github.michaelmassoni.tessera.core.settings.TesseraSettingsActivity
import io.github.michaelmassoni.tessera.core.settings.rememberLocalNetworkAccess
import io.github.michaelmassoni.tessera.feeds.data.AccountStore
import io.github.michaelmassoni.tessera.feeds.data.FeedsPrefs
import io.github.michaelmassoni.tessera.feeds.data.Source
import io.github.michaelmassoni.tessera.feeds.data.Subscriptions
import io.github.michaelmassoni.tessera.feeds.engine.SwipeAction
import io.github.michaelmassoni.tessera.feeds.sync.SyncWorker
import io.github.michaelmassoni.tessera.feeds.ui.YarrFields
import io.github.michaelmassoni.tessera.feeds.ui.YarrFieldsSaver
import io.github.michaelmassoni.tessera.feeds.ui.YarrSignInForm
import io.github.michaelmassoni.tessera.feeds.ui.YarrSignInState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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

    @Composable
    override fun categories(): List<SettingsCategory> {
        val context = LocalContext.current
        val store = remember { AccountStore(context) }
        val subscriptions = remember { Subscriptions(context) }
        var source by remember { mutableStateOf(store.source) }
        var prefs by remember { mutableStateOf(SyncPrefs.load(context)) }
        var keep by remember { mutableIntStateOf(FeedsPrefs.keepReadDays(context)) }
        var scale by remember { mutableFloatStateOf(FeedsPrefs.textScale(context)) }
        var swipeRight by remember { mutableStateOf(FeedsPrefs.swipeRight(context)) }
        var swipeLeft by remember { mutableStateOf(FeedsPrefs.swipeLeft(context)) }
        val sourceLabel = stringResource(if (source is Source.Yarr) R.string.source_yarr else R.string.source_phone)
        val minutes = prefs.interval.minutes.toInt()
        val syncSummary =
            when {
                prefs.interval == SyncInterval.Manual -> stringResource(R.string.settings_sync_summary_manual, sourceLabel)
                prefs.interval == SyncInterval.Day -> stringResource(R.string.settings_sync_summary_day, sourceLabel)
                minutes < 60 -> pluralStringResource(R.plurals.settings_sync_summary_minutes, minutes, sourceLabel, minutes)
                else -> pluralStringResource(R.plurals.settings_sync_summary_hours, minutes / 60, sourceLabel, minutes / 60)
            }
        return listOf(
            SettingsCategory(
                key = "sync",
                title = stringResource(R.string.settings_source_sync),
                icon = DesignR.drawable.ic_sync,
                summary = syncSummary,
            ) {
                SourceAndSync(
                    store = store,
                    subscriptions = subscriptions,
                    source = source,
                    onSourceChange = { source = it },
                    prefs = prefs,
                    onPrefsChange = { prefs = it },
                )
            },
            SettingsCategory(
                key = "reading",
                title = stringResource(R.string.settings_reading),
                icon = DesignR.drawable.ic_article,
                summary = "${pluralStringResource(R.plurals.days, keep, keep)} · ${scaleLabel(scale)}",
            ) {
                SettingsGroup {
                    ChoiceSetting(
                        title = stringResource(R.string.keep_read),
                        options = FeedsPrefs.KEEP_CHOICES,
                        selected = keep,
                        label = { pluralStringResource(R.plurals.days, it, it) },
                        onSelect = {
                            keep = it
                            FeedsPrefs.setKeepReadDays(context, it)
                        },
                    )
                    ChoiceSetting(
                        title = stringResource(R.string.text_size),
                        options = FeedsPrefs.TEXT_SCALES,
                        selected = scale,
                        label = { scaleLabel(it) },
                        onSelect = {
                            scale = it
                            FeedsPrefs.setTextScale(context, it)
                        },
                    )
                }
                SettingsHeader(stringResource(R.string.settings_swipe))
                SettingsGroup {
                    ChoiceSetting(
                        title = stringResource(R.string.swipe_right),
                        options = SwipeAction.entries,
                        selected = swipeRight,
                        label = { swipeLabel(it) },
                        onSelect = {
                            swipeRight = it
                            FeedsPrefs.setSwipeRight(context, it)
                        },
                    )
                    ChoiceSetting(
                        title = stringResource(R.string.swipe_left),
                        options = SwipeAction.entries,
                        selected = swipeLeft,
                        label = { swipeLabel(it) },
                        onSelect = {
                            swipeLeft = it
                            FeedsPrefs.setSwipeLeft(context, it)
                        },
                    )
                }
            },
        )
    }

    /**
     * Settings > Source & sync: where the feeds come from, as a choice on the page, with the yarr
     * sign-in (and Test connection) right under it; then how often to sync.
     */
    @Composable
    private fun ColumnScope.SourceAndSync(
        store: AccountStore,
        subscriptions: Subscriptions,
        source: Source,
        onSourceChange: (Source) -> Unit,
        prefs: SyncPrefs,
        onPrefsChange: (SyncPrefs) -> Unit,
    ) {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        // yarr picked but not connected yet, or the connected server being changed.
        var signingIn by rememberSaveable { mutableStateOf(false) }
        var confirmPhone by rememberSaveable { mutableStateOf(false) }
        val onYarr = source is Source.Yarr
        val work by remember { WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(SyncWorker.schedule.soonName) }
            .collectAsStateWithLifecycle(emptyList())
        val syncing = work.any { it.state == WorkInfo.State.RUNNING }

        SettingsHeader(stringResource(R.string.settings_source))
        SettingsGroup {
            RadioSettings {
                RadioSetting(
                    title = stringResource(R.string.source_phone),
                    summary = stringResource(R.string.source_phone_text),
                    selected = !onYarr && !signingIn,
                    onSelect = {
                        when {
                            signingIn && !onYarr -> signingIn = false
                            onYarr -> confirmPhone = true
                        }
                    },
                )
                RadioSetting(
                    title = stringResource(R.string.source_yarr),
                    summary = stringResource(R.string.source_yarr_text),
                    selected = onYarr || signingIn,
                    onSelect = { if (!onYarr) signingIn = true },
                )
            }
            if (!signingIn && source is Source.Yarr) {
                InfoSetting(
                    title = stringResource(R.string.settings_server),
                    summary = source.username?.let { stringResource(R.string.source_yarr_user, it, source.address) } ?: source.address,
                    onClick = { signingIn = true },
                    external = false,
                )
            }
        }
        if (signingIn) {
            val initial = (source as? Source.Yarr)?.let { YarrFields(it.address, it.username.orEmpty()) } ?: YarrFields()
            var fields by rememberSaveable(stateSaver = YarrFieldsSaver) { mutableStateOf(initial) }
            val network = rememberLocalNetworkAccess()
            val sign = remember { YarrSignInState(network) { subscriptions.useYarr(it.address, it.username, it.password) } }
            val connect: () -> Unit = {
                scope.launch {
                    sign.connect(fields) {
                        signingIn = false
                        onSourceChange(store.source)
                    }
                }
            }
            Column(Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.connect_yarr_text),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                YarrSignInForm(fields, { fields = it }, sign.problem, enabled = !sign.working, test = sign.test, onDone = { connect() })
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    TextButton(onClick = { signingIn = false }, enabled = !sign.working) { Text(stringResource(R.string.cancel)) }
                    Button(
                        onClick = { connect() },
                        enabled = !sign.working && !sign.test.running && fields.address.isNotBlank(),
                    ) {
                        if (sign.working) {
                            CircularProgressIndicator(Modifier.size(ButtonDefaults.IconSize), strokeWidth = 2.dp)
                        } else {
                            Text(stringResource(R.string.connect))
                        }
                    }
                }
            }
        }

        SettingsHeader(stringResource(R.string.settings_sync))
        SettingsGroup {
            SyncSettings(
                prefs = prefs,
                onChange = {
                    onPrefsChange(it)
                    SyncPrefs.save(context, it)
                    SyncWorker.schedule.apply(context)
                },
                lastSync = remember(work) { store.lastSync },
                lastProblem = remember(work) { store.lastProblem },
                syncing = syncing,
                onSyncNow = { SyncWorker.schedule.soon(context, delaySeconds = 0) },
                server = remember(work) { store.yarr?.address },
            )
        }

        if (confirmPhone) {
            AlertDialog(
                onDismissRequest = { confirmPhone = false },
                title = { Text(stringResource(R.string.use_phone_title)) },
                text = { Text(stringResource(R.string.use_phone_text)) },
                confirmButton = {
                    TextButton(onClick = {
                        confirmPhone = false
                        subscriptions.usePhone()
                        onSourceChange(store.source)
                    }) { Text(stringResource(R.string.use_phone)) }
                },
                dismissButton = { TextButton(onClick = { confirmPhone = false }) { Text(stringResource(R.string.cancel)) } },
            )
        }
    }

    override val importExport: @Composable ColumnScope.() -> Unit = {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val subscriptions = remember { Subscriptions(context) }
        val importFailed = stringResource(R.string.import_failed)
        val exportFailed = stringResource(R.string.export_failed)
        val res = LocalResources.current

        val importer =
            rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                uri ?: return@rememberLauncherForActivityResult
                scope.launch {
                    val text =
                        withContext(Dispatchers.IO) {
                            runCatching { context.contentResolver.openInputStream(uri)?.use { String(it.readBytes()) } }.getOrNull()
                        }
                    val n = text?.let { subscriptions.importOpml(it) }
                    val message = if (n == null) importFailed else res.getQuantityString(R.plurals.imported, n, n)
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                }
            }
        val exporter =
            rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/x-opml")) { uri ->
                uri ?: return@rememberLauncherForActivityResult
                scope.launch {
                    val ok =
                        withContext(Dispatchers.IO) {
                            runCatching {
                                context.contentResolver.openOutputStream(uri)?.use { it.write(subscriptions.exportOpml().toByteArray()) }
                            }.isSuccess
                        }
                    if (!ok) Toast.makeText(context, exportFailed, Toast.LENGTH_SHORT).show()
                }
            }

        SettingsGroup {
            InfoSetting(
                stringResource(R.string.import_opml),
                stringResource(R.string.import_opml_summary),
                onClick = { importer.launch(arrayOf("*/*")) },
                external = false,
            )
            InfoSetting(
                stringResource(R.string.export_opml),
                stringResource(R.string.export_opml_summary),
                onClick = { exporter.launch("feeds.opml") },
                external = false,
            )
        }
    }

    @Composable
    private fun scaleLabel(scale: Float): String =
        stringResource(
            when {
                scale < 1f -> R.string.text_small
                scale == 1f -> R.string.text_default
                scale < 1.2f -> R.string.text_large
                else -> R.string.text_largest
            },
        )
}

@Composable
private fun swipeLabel(action: SwipeAction): String =
    stringResource(
        when (action) {
            SwipeAction.ToggleRead -> R.string.swipe_toggle_read
            SwipeAction.ToggleStar -> R.string.swipe_toggle_star
            SwipeAction.None -> R.string.swipe_none
        },
    )
