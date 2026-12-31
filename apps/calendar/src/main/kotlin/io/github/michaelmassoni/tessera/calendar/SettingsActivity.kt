package io.github.michaelmassoni.tessera.calendar

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import androidx.work.WorkManager
import io.github.michaelmassoni.tessera.calendar.data.BirthdayCalendar
import io.github.michaelmassoni.tessera.calendar.data.CalendarRepository
import io.github.michaelmassoni.tessera.calendar.data.DefaultCalendar
import io.github.michaelmassoni.tessera.calendar.engine.CalendarInfo
import io.github.michaelmassoni.tessera.calendar.sync.CalendarAccounts
import io.github.michaelmassoni.tessera.calendar.sync.CalendarDavStore
import io.github.michaelmassoni.tessera.calendar.sync.CalendarSyncWorker
import io.github.michaelmassoni.tessera.calendar.ui.calendarName
import io.github.michaelmassoni.tessera.calendar.ui.isDeviceCalendar
import io.github.michaelmassoni.tessera.core.dav.CollectionsDialog
import io.github.michaelmassoni.tessera.core.dav.DavAccount
import io.github.michaelmassoni.tessera.core.dav.RemoteCollection
import io.github.michaelmassoni.tessera.core.dav.SignInDialog
import io.github.michaelmassoni.tessera.core.dav.SyncInterval
import io.github.michaelmassoni.tessera.core.dav.SyncPrefs
import io.github.michaelmassoni.tessera.core.dav.SyncSettings
import io.github.michaelmassoni.tessera.core.settings.ChoiceSetting
import io.github.michaelmassoni.tessera.core.settings.InfoSetting
import io.github.michaelmassoni.tessera.core.settings.LauncherIcon
import io.github.michaelmassoni.tessera.core.settings.SettingsCategory
import io.github.michaelmassoni.tessera.core.settings.SettingsGroup
import io.github.michaelmassoni.tessera.core.settings.SwitchSetting
import io.github.michaelmassoni.tessera.core.settings.TesseraSettingsActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URI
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
        val store = remember { CalendarDavStore(context) }
        var dav by remember { mutableStateOf(store.account) }
        var prefs by remember { mutableStateOf(SyncPrefs.load(context)) }
        val access = context.checkSelfPermission(Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED
        // Signed in, with access to the system database the sync writes to.
        val a = dav.takeIf { access }
        // The calendars a new event can go in, read off the main thread.
        val calendars by produceState<List<CalendarInfo>?>(null, access) {
            value =
                if (!access) {
                    emptyList()
                } else {
                    withContext(Dispatchers.IO) {
                        runCatching { CalendarRepository(context.contentResolver).calendars() }
                            .getOrDefault(emptyList())
                    }
                }
        }
        val writable = calendars?.filter { it.writable }
        val choice = writable.orEmpty().size > 1
        var defaultId by remember { mutableStateOf(DefaultCalendar.get(context)) }
        val firstShown = stringResource(R.string.default_calendar_first_shown)
        val resources = LocalResources.current
        val label = { id: Long? ->
            writable?.firstOrNull { it.id == id }?.let { calendarLabel(it, resources) } ?: firstShown
        }
        val events =
            SettingsCategory(
                key = EVENTS,
                title = stringResource(R.string.settings_events),
                icon = DesignR.drawable.ic_event,
                summary = if (choice) label(defaultId) else stringResource(R.string.birthdays),
            ) {
                SettingsGroup {
                    // Once there is more than one calendar to choose from.
                    if (choice) {
                        ChoiceSetting(
                            title = stringResource(R.string.settings_default_calendar),
                            options = listOf<Long?>(null) + writable.orEmpty().map { it.id },
                            // A calendar that has gone (or can no longer take events) shows as the fallback.
                            selected = defaultId?.takeIf { id -> writable.orEmpty().any { it.id == id } },
                            label = { label(it) },
                            onSelect = { id ->
                                defaultId = id
                                DefaultCalendar.set(context, id)
                            },
                        )
                    }
                    BirthdaysSetting(existing = calendars.orEmpty().firstOrNull { it.birthdays }?.let { calendarLabel(it, resources) })
                }
            }
        return listOfNotNull(
            events.takeIf { access },
            SettingsCategory(
                key = SYNC,
                title = stringResource(R.string.settings_sync),
                icon = DesignR.drawable.ic_sync,
                summary =
                    if (a == null) {
                        stringResource(R.string.settings_sync_summary_off)
                    } else {
                        syncSummary(a.username, prefs.interval)
                    },
            ) {
                SettingsGroup {
                    SyncPage(
                        store = store,
                        access = access,
                        dav = dav,
                        onDav = { dav = it },
                        prefs = prefs,
                        onPrefs = { prefs = it },
                    )
                }
            },
        )
    }

    /** The Birthdays calendar on or off, asking for the contacts first. [existing] is another calendar that has them. */
    @Composable
    private fun BirthdaysSetting(existing: String?) {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        var on by remember { mutableStateOf(BirthdayCalendar.isOn(context)) }
        var denied by rememberSaveable { mutableStateOf(false) }
        var failed by remember { mutableStateOf(false) }

        fun set(value: Boolean) {
            on = value
            denied = false
            scope.launch {
                failed = withContext(Dispatchers.IO) { runCatching { BirthdayCalendar.set(context.applicationContext, value) } }.isFailure
                on = BirthdayCalendar.isOn(context)
            }
        }
        val ask =
            rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                if (granted) {
                    set(true)
                } else {
                    // Android no longer asks after two refusals: only the app's own page can change it.
                    if (denied && !shouldShowRequestPermissionRationale(Manifest.permission.READ_CONTACTS)) {
                        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri()))
                    }
                    denied = true
                }
            }
        SwitchSetting(
            title = stringResource(R.string.settings_birthdays),
            checked = on,
            onCheckedChange = {
                if (it && !BirthdayCalendar.allowed(context)) ask.launch(Manifest.permission.READ_CONTACTS) else set(it)
            },
            summary =
                when {
                    failed -> stringResource(R.string.settings_birthdays_failed)
                    denied -> stringResource(R.string.settings_birthdays_denied)
                    existing != null && !on -> stringResource(R.string.settings_birthdays_twice, existing)
                    else -> stringResource(R.string.settings_birthdays_summary)
                },
        )
    }

    /** Sync with a CalDAV server (docs/sync.md), with its dialogs. */
    @Composable
    private fun ColumnScope.SyncPage(
        store: CalendarDavStore,
        access: Boolean,
        dav: DavAccount?,
        onDav: (DavAccount?) -> Unit,
        prefs: SyncPrefs,
        onPrefs: (SyncPrefs) -> Unit,
    ) {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        var pastDays by remember { mutableIntStateOf(CalendarAccounts.pastDays(context)) }
        var signingIn by rememberSaveable { mutableStateOf(false) }
        var picking by remember { mutableStateOf<List<RemoteCollection>?>(null) }
        var signingOut by remember { mutableStateOf(false) }
        val work by remember { WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(CalendarSyncWorker.schedule.soonName) }
            .collectAsStateWithLifecycle(emptyList())
        val syncing = work.any { it.state == WorkInfo.State.RUNNING }
        val alsoDavx5 = stringResource(R.string.sync_also_davx5)
        val alsoOther = stringResource(R.string.sync_also_other)

        if (!access) {
            // Synced calendars go into the system calendar database, which needs calendar access.
            InfoSetting(
                stringResource(R.string.sync_with_server),
                stringResource(R.string.settings_sync_needs_access),
                onClick = { startActivity(Intent(context, MainActivity::class.java)) },
                external = false,
            )
        } else if (dav == null) {
            InfoSetting(
                stringResource(R.string.sync_with_server),
                stringResource(R.string.settings_sync_off),
                onClick = { signingIn = true },
                external = false,
            )
        } else {
            InfoSetting(
                stringResource(R.string.settings_server),
                stringResource(R.string.settings_server_summary, dav.username, dav.address),
            )
            InfoSetting(stringResource(R.string.settings_calendars), stringResource(R.string.settings_calendars_summary), onClick = {
                scope.launch {
                    picking =
                        runCatching {
                            CalendarAccounts.remoteCalendars(
                                context,
                            )
                        }.getOrDefault(emptyList()).withNotes(context, alsoDavx5, alsoOther)
                }
            }, external = false)
            ChoiceSetting(
                title = stringResource(R.string.settings_past),
                options = listOf(30, 90, 180, 365, 0),
                selected = pastDays,
                label = { pastLabel(it) },
                onSelect = { d ->
                    pastDays = d
                    CalendarAccounts.setPastDays(context, d)
                    CalendarSyncWorker.schedule.soon(context, delaySeconds = 0)
                },
            )
            SyncSettings(
                prefs = prefs,
                onChange = {
                    onPrefs(it)
                    SyncPrefs.save(context, it)
                    CalendarSyncWorker.schedule.apply(context)
                    CalendarAccounts.applyAutoSync(context)
                },
                lastSync = remember(work) { store.lastSync },
                lastProblem = remember(work) { store.lastProblem },
                syncing = syncing,
                onSyncNow = { CalendarSyncWorker.schedule.soon(context, delaySeconds = 0) },
                server = remember(work) { store.account?.address },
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
                notFound = stringResource(R.string.problem_not_caldav),
                signIn = { CalendarAccounts.signIn(context, it.address, it.username, it.password) },
                onDismiss = { signingIn = false },
            ) { calendars ->
                signingIn = false
                onDav(store.account)
                picking = calendars.withNotes(context, alsoDavx5, alsoOther)
            }
        }
        picking?.let { calendars ->
            val synced = remember(calendars) { CalendarAccounts.syncedHrefs(context) }
            CollectionsDialog(
                title = stringResource(R.string.setup_pick_title),
                collections = calendars,
                // At first, every calendar not already synced by another app.
                initiallyChosen = calendars.filter { if (synced.isEmpty()) it.note == null else it.href in synced }.map { it.href }.toSet(),
                empty = stringResource(R.string.no_server_calendars),
                confirm = stringResource(R.string.use_calendars),
                onConfirm = { chosen ->
                    CalendarAccounts.useCalendars(context, calendars.filter { it.href in chosen })
                    picking = null
                },
                onDismiss = { picking = null },
            )
        }
        if (signingOut) {
            AlertDialog(
                onDismissRequest = { signingOut = false },
                title = { Text(stringResource(R.string.sign_out)) },
                text = { Text(stringResource(R.string.sign_out_text)) },
                confirmButton = {
                    TextButton(onClick = {
                        CalendarAccounts.signOut(context)
                        onDav(null)
                        signingOut = false
                    }) { Text(stringResource(R.string.sign_out)) }
                },
                dismissButton = { TextButton(onClick = { signingOut = false }) { Text(stringResource(R.string.cancel)) } },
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

    @Composable
    private fun pastLabel(days: Int): String =
        if (days == 0) stringResource(R.string.past_keep_all) else pluralStringResource(R.plurals.past_days, days, days)

    /** A calendar's name with its account, as the editor shows it: two accounts often both have a "Personal". */
    private fun calendarLabel(
        calendar: CalendarInfo,
        resources: Resources,
    ): String {
        val name = calendarName(calendar, resources)
        val account = calendar.accountName
        return if (isDeviceCalendar(calendar) || account.isBlank() || account == name) {
            name
        } else {
            resources.getString(R.string.calendar_with_account, name, account)
        }
    }

    companion object {
        /** The Sync category's key, to open settings straight on it. */
        const val SYNC = "sync"

        /** The Events category's key. */
        const val EVENTS = "events"
    }
}

/** Marks calendars another app (DAVx5) already syncs from the same server. */
internal fun List<RemoteCollection>.withNotes(
    context: Context,
    davx5: String,
    other: String,
): List<RemoteCollection> {
    val elsewhere = CalendarAccounts.syncedElsewhere(context)
    return map { c ->
        val type = runCatching { elsewhere[URI(c.href).path.trimEnd('/')] }.getOrNull()
        if (type == null) c else c.copy(note = if (type == CalendarAccounts.DAVX5) davx5 else other)
    }
}
