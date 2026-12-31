package io.github.michaelmassoni.tessera.journal

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import io.github.michaelmassoni.tessera.core.settings.InfoSetting
import io.github.michaelmassoni.tessera.core.settings.LauncherIcon
import io.github.michaelmassoni.tessera.core.settings.SettingsCategory
import io.github.michaelmassoni.tessera.core.settings.SettingsGroup
import io.github.michaelmassoni.tessera.core.settings.SettingsNote
import io.github.michaelmassoni.tessera.core.settings.SwitchSetting
import io.github.michaelmassoni.tessera.core.settings.TesseraSettingsActivity
import io.github.michaelmassoni.tessera.core.settings.Unlock
import io.github.michaelmassoni.tessera.core.settings.securityCategory
import io.github.michaelmassoni.tessera.journal.data.JournalState
import io.github.michaelmassoni.tessera.journal.engine.Entry
import io.github.michaelmassoni.tessera.journal.engine.MarkdownZip
import io.github.michaelmassoni.tessera.journal.reminders.DailyReminder
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.LocalDate
import java.time.LocalTime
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
    override fun categories(): List<SettingsCategory> =
        listOf(
            writing(),
            notifications(),
            securityCategory(this, stringResource(R.string.settings_screenshots_summary)),
        )

    @Composable
    private fun writing(): SettingsCategory {
        val settings = remember { JournalSettings(this) }
        var questions by remember { mutableStateOf(settings.questions) }
        var streaks by remember { mutableStateOf(settings.streaks) }
        return SettingsCategory(
            key = "writing",
            title = stringResource(R.string.settings_writing),
            icon = DesignR.drawable.ic_edit,
            summary = stringResource(if (questions) R.string.settings_questions_on else R.string.settings_questions_off),
        ) {
            SettingsGroup {
                SwitchSetting(
                    title = stringResource(R.string.settings_questions),
                    summary = stringResource(R.string.settings_questions_summary),
                    checked = questions,
                    onCheckedChange = {
                        questions = it
                        settings.questions = it
                    },
                )
                SwitchSetting(
                    title = stringResource(R.string.settings_streaks),
                    summary = stringResource(R.string.settings_streaks_summary),
                    checked = streaks,
                    onCheckedChange = {
                        streaks = it
                        settings.streaks = it
                    },
                )
            }
        }
    }

    @Composable
    private fun notifications(): SettingsCategory {
        val settings = remember { JournalSettings(this) }
        var reminder by remember { mutableStateOf(settings.reminder) }
        var time by remember { mutableStateOf(settings.reminderTime) }
        val clock = DailyReminder.clock(this, time)
        return SettingsCategory(
            key = "notifications",
            title = stringResource(R.string.settings_notifications),
            icon = DesignR.drawable.ic_notifications,
            summary =
                if (reminder) {
                    stringResource(
                        R.string.settings_reminder_at,
                        clock,
                    )
                } else {
                    stringResource(R.string.settings_reminder_off)
                },
        ) {
            SettingsGroup {
                var picking by rememberSaveable { mutableStateOf(false) }

                fun set(on: Boolean) {
                    reminder = on
                    settings.reminder = on
                    DailyReminder.schedule(this@SettingsActivity)
                }
                val ask =
                    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                        if (granted) set(true) else say(getString(R.string.notifications_blocked))
                    }
                SwitchSetting(
                    title = stringResource(R.string.settings_reminder),
                    summary = stringResource(R.string.settings_reminder_summary),
                    checked = reminder,
                    onCheckedChange = { on ->
                        if (on && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                        ) {
                            ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            set(on)
                        }
                    },
                )
                if (reminder) {
                    InfoSetting(stringResource(R.string.settings_reminder_time), clock, onClick = { picking = true }, external = false)
                }
                if (picking) {
                    TimeDialog(
                        time,
                        onPick = {
                            picking = false
                            time = it
                            settings.reminderTime = it
                            DailyReminder.schedule(this@SettingsActivity)
                        },
                        onDismiss = { picking = false },
                    )
                }
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun TimeDialog(
        time: LocalTime,
        onPick: (LocalTime) -> Unit,
        onDismiss: () -> Unit,
    ) {
        val picker = rememberTimePickerState(initialHour = time.hour, initialMinute = time.minute)
        AlertDialog(
            onDismissRequest = onDismiss,
            confirmButton = {
                TextButton(onClick = { onPick(LocalTime.of(picker.hour, picker.minute)) }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
            text = { TimePicker(picker) },
        )
    }

    // ---- Import and export ----

    override val importExport: @Composable ColumnScope.() -> Unit = {
        var warn by rememberSaveable { mutableStateOf(false) }
        val importer =
            rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(::importFrom) }
        val exporter =
            rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri -> uri?.let(::exportTo) }
        SettingsGroup {
            InfoSetting(
                title = stringResource(R.string.import_pages),
                summary = stringResource(R.string.import_summary),
                onClick = { importer.launch(arrayOf("application/zip", "application/octet-stream")) },
                external = false,
            )
            InfoSetting(
                title = stringResource(R.string.export_pages),
                summary = stringResource(R.string.export_summary),
                onClick = { warn = true },
                external = false,
            )
        }
        SettingsNote(stringResource(R.string.backup_warning))
        if (warn) {
            AlertDialog(
                onDismissRequest = { warn = false },
                title = { Text(stringResource(R.string.export_warning_title)) },
                text = { Text(stringResource(R.string.export_warning_text)) },
                confirmButton = {
                    TextButton(onClick = {
                        warn = false
                        Unlock.thenRun(this@SettingsActivity) { exporter.launch(getString(R.string.export_file_name, LocalDate.now())) }
                    }) { Text(stringResource(R.string.export)) }
                },
                dismissButton = { TextButton(onClick = { warn = false }) { Text(stringResource(R.string.cancel)) } },
            )
        }
    }

    // In the app's scope, not this screen's: leaving it doesn't stop them halfway.
    private fun exportTo(uri: Uri) {
        val app = journal
        app.scope.launch {
            val count =
                withContext(app.writes) {
                    try {
                        app.store.load()
                        val pages = (app.store.state.value as? JournalState.Ready)?.entries?.values ?: return@withContext null
                        val out = contentResolver.openOutputStream(uri, "wt") ?: return@withContext null
                        MarkdownZip.write(out, pages, app.store::photo)
                        pages.size
                    } catch (_: IOException) {
                        null
                    }
                }
            say(if (count == null) getString(R.string.export_failed) else resources.getQuantityString(R.plurals.exported, count, count))
        }
    }

    private fun importFrom(uri: Uri) {
        val app = journal
        app.scope.launch {
            val result =
                withContext(app.writes) {
                    try {
                        app.store.load()
                        val pages =
                            contentResolver.openInputStream(uri)?.use { input ->
                                MarkdownZip.read(input) { name, bytes -> app.store.addPhoto(bytes, png = name.endsWith(".png")) }
                            }
                        pages?.let(::keep)
                    } catch (_: IOException) {
                        null
                    } catch (_: IllegalArgumentException) {
                        // A broken zip can hold names that aren't text.
                        null
                    }
                }
            say(result ?: getString(R.string.import_failed))
        }
    }

    /** Adds [pages] whose day has none. @return what to say about it, or null if one couldn't be saved. */
    private fun keep(pages: List<Entry>): String? {
        val store = journal.store
        val taken = (store.state.value as? JournalState.Ready)?.entries ?: return null
        val new = pages.filter { it.date !in taken }
        val skipped = pages.count { it.date in taken }
        if (!new.all { page -> store.update(page.date) { page.copy(created = it.created) } }) return null
        return listOfNotNull(
            if (new.isEmpty() && skipped == 0) getString(R.string.import_nothing) else null,
            if (new.isNotEmpty()) resources.getQuantityString(R.plurals.imported, new.size, new.size) else null,
            if (skipped > 0) resources.getQuantityString(R.plurals.import_skipped, skipped, skipped) else null,
        ).joinToString(". ")
    }

    private fun say(message: String) = Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()
}
