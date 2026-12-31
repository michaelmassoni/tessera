package io.github.michaelmassoni.tessera.core.settings

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.core.design.TesseraPasswordField
import io.github.michaelmassoni.tessera.core.design.TesseraPreviews
import io.github.michaelmassoni.tessera.core.design.TesseraTheme
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** What the automatic backups page shows. */
@Immutable
data class AutoBackupPage(
    /** This app's name, which the page says runs the backups. */
    val appLabel: String = "",
    /** Null while it's being read. */
    val state: AutoBackupState? = null,
    /** Another app already makes them. */
    val elsewhere: AutoBackupElsewhere? = null,
)

/** What the page can do. */
@Immutable
data class AutoBackupActions(
    /** Asks for a folder; choosing one turns backups on. */
    val chooseFolder: () -> Unit = {},
    val turnOff: () -> Unit = {},
    val setInterval: (BackupInterval) -> Unit = {},
    val setPassword: (String?) -> Unit = {},
    val backUpNow: () -> Unit = {},
    val openOther: (AutoBackupElsewhere) -> Unit = {},
)

/** Its row on the Backup page. */
@Composable
internal fun AutoBackupPage.summary(): String =
    when {
        state?.on == true && state.problem != null -> stringResource(R.string.auto_backup_failed_title)
        state?.on == true -> stringResource(R.string.auto_backup_summary_on, stringResource(state.interval.label()), state.folderName)
        elsewhere != null -> stringResource(R.string.auto_backup_summary_elsewhere, elsewhere.label)
        else -> stringResource(R.string.auto_backup_summary_off)
    }

private fun BackupInterval.label() =
    when (this) {
        BackupInterval.Daily -> R.string.auto_backup_daily
        BackupInterval.Weekly -> R.string.auto_backup_weekly
        BackupInterval.Monthly -> R.string.auto_backup_monthly
    }

@Composable
internal fun ColumnScope.AutoBackupSection(
    page: AutoBackupPage,
    actions: AutoBackupActions,
) {
    val state = page.state
    if (state == null) {
        CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).padding(48.dp))
        return
    }
    if (!state.on && page.elsewhere != null) {
        Elsewhere(page.elsewhere, actions)
        return
    }
    var asking by rememberSaveable { mutableStateOf(false) }
    SettingsGroup {
        SwitchSetting(
            title = stringResource(R.string.auto_backup_switch),
            summary = stringResource(R.string.auto_backup_switch_summary),
            checked = state.on,
            onCheckedChange = { if (it) actions.chooseFolder() else actions.turnOff() },
        )
        if (state.on) {
            if (state.problem != null) Problem(AutoBackup.describe(LocalContext.current, state.problem, state.missed))
            InfoSetting(
                stringResource(R.string.auto_backup_last),
                listOfNotNull(
                    state.lastGood?.let { stamp(it) } ?: stringResource(R.string.auto_backup_none_yet),
                    state.leftOut.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.auto_backup_left_out, it.joinToString(", ")) },
                ).joinToString("\n"),
            )
            InfoSetting(
                stringResource(R.string.auto_backup_now),
                stringResource(R.string.auto_backup_now_summary),
                onClick = actions.backUpNow,
                external = false,
            )
            InfoSetting(stringResource(R.string.auto_backup_folder), state.folderName, onClick = actions.chooseFolder, external = false)
            ChoiceSetting(
                title = stringResource(R.string.auto_backup_interval),
                options = BackupInterval.entries,
                selected = state.interval,
                label = { stringResource(it.label()) },
                onSelect = actions.setInterval,
            )
            InfoSetting(
                stringResource(R.string.auto_backup_password),
                stringResource(if (state.encrypted) R.string.auto_backup_password_on else R.string.auto_backup_password_off),
                onClick = { asking = true },
                external = false,
            )
        }
    }
    if (!state.on) {
        SettingsNote(stringResource(R.string.auto_backup_intro))
        return
    }
    if (asking) {
        SetPasswordDialog(
            replacing = state.encrypted,
            onSet = {
                asking = false
                actions.setPassword(it)
            },
            onDismiss = { asking = false },
        )
    }
    SettingsNote(pluralStringResource(R.plurals.auto_backup_keeps, AutoBackupRules.KEEP, AutoBackupRules.KEEP, page.appLabel))
}

@Composable
private fun Elsewhere(
    other: AutoBackupElsewhere,
    actions: AutoBackupActions,
) {
    SettingsGroup {
        if (other.problem) Problem(stringResource(R.string.auto_backup_elsewhere_problem, other.label))
        InfoSetting(
            stringResource(R.string.auto_backup_summary_elsewhere, other.label),
            listOfNotNull(
                other.lastGood?.let { stringResource(R.string.auto_backup_elsewhere_last, stamp(it)) },
                stringResource(R.string.auto_backup_elsewhere_text, other.label),
            ).joinToString("\n"),
            onClick = { actions.openOther(other) },
        )
    }
}

@Composable
private fun stamp(time: Long): String {
    val context = LocalContext.current
    return remember(time) {
        DateUtils.formatDateTime(
            context,
            time,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Problem(text: String) {
    SegmentedListItem(
        shapes = tileShapes(),
        colors = tileColors(),
        leadingContent = {
            Icon(painterResource(DesignR.drawable.ic_warning), contentDescription = null, tint = MaterialTheme.colorScheme.error)
        },
        supportingContent = { Text(text) },
    ) { Text(stringResource(R.string.auto_backup_failed_title)) }
}

/** Sets, changes or removes the password. Typed twice, as nobody can recover it. Not kept over a rotation: it's a password. */
@Composable
private fun SetPasswordDialog(
    replacing: Boolean,
    onSet: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var password by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    val long = password.length >= MIN_PASSWORD
    val same = password == again
    val set = { if (long && same) onSet(password) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (replacing) R.string.auto_backup_password_change else R.string.auto_backup_password_set)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.auto_backup_password_text))
                if (replacing) Text(stringResource(R.string.auto_backup_password_old))
                TesseraPasswordField(
                    password,
                    { password = it },
                    stringResource(R.string.auto_backup_password),
                    Modifier.fillMaxWidth(),
                    supportingText = pluralStringResource(R.plurals.auto_backup_password_length, MIN_PASSWORD, MIN_PASSWORD),
                )
                TesseraPasswordField(
                    again,
                    { again = it },
                    stringResource(R.string.auto_backup_password_again),
                    Modifier.fillMaxWidth(),
                    isError = again.isNotEmpty() && !same,
                    showLabel = stringResource(R.string.auto_backup_password_show_again),
                    supportingText = if (again.isNotEmpty() && !same) stringResource(R.string.auto_backup_password_differs) else null,
                    onDone = set,
                )
                if (replacing) TextButton(onClick = { onSet(null) }) { Text(stringResource(R.string.auto_backup_password_remove)) }
            }
        },
        confirmButton = {
            TextButton(onClick = set, enabled = long && same) { Text(stringResource(R.string.auto_backup_password_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.settings_cancel)) } },
    )
}

private const val MIN_PASSWORD = 8

/** Asks for the password of an encrypted backup before restoring it. */
@Composable
internal fun BackupPasswordDialog(
    wrong: Boolean,
    onOpen: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var password by remember { mutableStateOf("") }
    val open = { if (password.isNotEmpty()) onOpen(password) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.restore_password_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.restore_password_text))
                TesseraPasswordField(
                    password,
                    { password = it },
                    stringResource(R.string.auto_backup_password),
                    Modifier.fillMaxWidth(),
                    isError = wrong && password.isEmpty(),
                    supportingText = if (wrong && password.isEmpty()) stringResource(R.string.restore_password_wrong) else null,
                    onDone = open,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = open, enabled = password.isNotEmpty()) { Text(stringResource(R.string.restore_password_open)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.restore_cancel)) } },
    )
}

private val previewOn =
    AutoBackupState(
        on = true,
        folder = "content://folder",
        folderName = "Backups",
        lastGood = 1_797_909_300_000,
        leftOut = listOf("Authenticator"),
    )

@Composable
private fun PagePreview(page: AutoBackupPage) = SettingsPreview(category = SettingsCategory.AUTO_BACKUP, autoBackup = page)

@TesseraPreviews
@Composable
private fun AutoBackupPreview() = PagePreview(AutoBackupPage("Notes", previewOn))

@TesseraPreviews
@Composable
private fun AutoBackupOffPreview() = PagePreview(AutoBackupPage("Notes", AutoBackupState()))

@TesseraPreviews
@Composable
private fun AutoBackupProblemPreview() =
    PagePreview(AutoBackupPage("Notes", previewOn.copy(problem = AutoBackupProblem.Folder, sealedKey = "sealed", leftOut = emptyList())))

@TesseraPreviews
@Composable
private fun AutoBackupElsewherePreview() =
    PagePreview(AutoBackupPage("Clock", AutoBackupState(), AutoBackupElsewhere("notes", "Notes", 1_797_909_300_000, problem = false)))

@TesseraPreviews
@Composable
private fun SetPasswordDialogPreview() {
    TesseraTheme(dynamicColor = false) {
        Surface(Modifier.fillMaxSize()) { SetPasswordDialog(replacing = true, onSet = {}, onDismiss = {}) }
    }
}

@TesseraPreviews
@Composable
private fun BackupPasswordDialogPreview() {
    TesseraTheme(dynamicColor = false) {
        Surface(Modifier.fillMaxSize()) { BackupPasswordDialog(wrong = true, onOpen = {}, onDismiss = {}) }
    }
}
