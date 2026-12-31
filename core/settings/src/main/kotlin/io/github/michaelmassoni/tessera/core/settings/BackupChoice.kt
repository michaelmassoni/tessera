package io.github.michaelmassoni.tessera.core.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.core.design.TesseraPreviews
import io.github.michaelmassoni.tessera.core.design.TesseraTheme
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** An installed Tessera app, as the page before "Back up all Tessera apps" lists it. */
@Immutable
data class BackupCandidate(
    val packageName: String,
    val label: String,
    val icon: ImageBitmap? = null,
    /** The app the person is in. */
    val own: Boolean = false,
    /** Why it can't be backed up, or null if it can. */
    val problem: Problem? = null,
) {
    enum class Problem {
        /** Signed by someone else (F-Droid beside GitHub), so it doesn't answer this app. */
        OtherSignature,

        /** From before apps could be backed up together. */
        TooOld,
    }

    /** Its backup holds what it keeps encrypted on the phone, readable by anyone with the file: see [PRIVATE]. */
    val unencrypted: Boolean get() = packageName in PRIVATE

    internal companion object {
        const val AUTHENTICATOR = "io.github.michaelmassoni.tessera.authenticator"
        const val JOURNAL = "io.github.michaelmassoni.tessera.journal"

        /** Apps that automatic backups leave out unless they're encrypted: Authenticator's keys and Journal's pages. */
        val PRIVATE = setOf(AUTHENTICATOR, JOURNAL)
    }
}

/**
 * The apps found, and which of them to back up: all that can be, less those turned [off]. Every
 * backup starts with all of them on, so an app isn't missing from it because of a choice made
 * months ago.
 */
@Immutable
data class BackupChoice(
    val apps: List<BackupCandidate>,
    val off: Set<String> = emptySet(),
) {
    val available: List<BackupCandidate> get() = apps.filter { it.problem == null }
    val unavailable: List<BackupCandidate> get() = apps.filter { it.problem != null }
    val chosen: List<BackupCandidate> get() = available.filter { it.packageName !in off }

    fun isOn(app: BackupCandidate): Boolean = app.problem == null && app.packageName !in off

    companion object {
        /** This app first, then the others by name. */
        fun of(
            apps: List<BackupCandidate>,
            off: Set<String> = emptySet(),
        ) = BackupChoice(apps.sortedWith(compareBy<BackupCandidate> { !it.own }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.label }), off)
    }
}

/** The list of apps, each with a switch. [choice] is null while they're being looked for. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ColumnScope.BackupChoiceList(
    choice: BackupChoice?,
    onToggle: (packageName: String, on: Boolean) -> Unit,
) {
    if (choice == null) {
        CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).padding(48.dp))
        return
    }
    Text(
        pluralStringResource(R.plurals.backup_choose_found, choice.apps.size, choice.apps.size),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
    SettingsGroup {
        choice.available.forEach { app ->
            val on = choice.isOn(app)
            val note =
                when {
                    app.packageName == BackupCandidate.JOURNAL -> stringResource(R.string.backup_choose_unencrypted_journal)
                    app.unencrypted -> stringResource(R.string.backup_choose_unencrypted)
                    app.own -> stringResource(R.string.backup_choose_own)
                    else -> null
                }
            SegmentedListItem(
                checked = on,
                onCheckedChange = { onToggle(app.packageName, it) },
                shapes = tileShapes(),
                colors = tileColors(),
                leadingContent = { CandidateIcon(app) },
                supportingContent = note?.let { { Text(it) } },
                trailingContent = { Switch(checked = on, onCheckedChange = null) },
                modifier = Modifier.semantics { role = Role.Switch },
            ) { Text(app.label) }
        }
    }
    if (choice.unavailable.isNotEmpty()) {
        SettingsHeader(stringResource(R.string.backup_choose_unavailable))
        SettingsGroup {
            choice.unavailable.forEach { app ->
                SegmentedListItem(
                    shapes = tileShapes(),
                    colors = tileColors(),
                    leadingContent = { CandidateIcon(app) },
                    supportingContent = {
                        Text(
                            stringResource(
                                when (app.problem) {
                                    BackupCandidate.Problem.OtherSignature -> R.string.backup_choose_other_signature
                                    else -> R.string.backup_choose_too_old
                                },
                            ),
                        )
                    },
                ) { Text(app.label) }
            }
        }
    }
}

@Composable
private fun CandidateIcon(app: BackupCandidate) {
    if (app.icon != null) {
        Image(app.icon, contentDescription = null, modifier = Modifier.size(40.dp))
    } else {
        Icon(painterResource(DesignR.drawable.ic_android), contentDescription = null, modifier = Modifier.size(40.dp))
    }
}

/** Stays below the list, however many apps there are: how many are chosen, and nothing to press when none are. */
@Composable
internal fun BackupChoiceButton(
    choice: BackupChoice?,
    onBackUp: () -> Unit,
) {
    val count = choice?.chosen?.size ?: 0
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), contentAlignment = Alignment.Center) {
            Button(onClick = onBackUp, enabled = count > 0, modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth()) {
                Text(
                    if (count > 0) {
                        pluralStringResource(R.plurals.backup_choose_action, count, count)
                    } else {
                        stringResource(R.string.backup_choose_none)
                    },
                )
            }
        }
    }
}

/** After a suite backup: which apps are in the file and which aren't. Stays until it's read. */
@Composable
internal fun BackupResultDialog(
    results: List<AppResult>,
    onDismiss: () -> Unit,
) {
    val named = results.groupBy({ it.outcome }, { it.label }).mapValues { (_, labels) -> labels.joinToString(", ") }
    val failed = named[AppResult.Outcome.Failed]
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (failed != null) {
                    stringResource(R.string.backup_incomplete_title)
                } else {
                    val count = results.count { it.outcome == AppResult.Outcome.BackedUp }
                    pluralStringResource(R.plurals.backup_all_done, count, count)
                },
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                failed?.let { Text(stringResource(R.string.backup_result_failed, it)) }
                named[AppResult.Outcome.BackedUp]?.let { Text(stringResource(R.string.backup_result_saved, it)) }
                named[AppResult.Outcome.LeftOut]?.let { Text(stringResource(R.string.backup_result_left_out, it)) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.backup_incomplete_ok)) } },
    )
}

@TesseraPreviews
@Composable
private fun BackupResultDialogPreview() {
    TesseraTheme(dynamicColor = false) {
        Surface(Modifier.fillMaxSize()) {
            BackupResultDialog(
                listOf("Notes", "Clock", "Tasks").map { AppResult(it, it, AppResult.Outcome.BackedUp) } +
                    AppResult("music", "Music", AppResult.Outcome.Failed) +
                    AppResult("authenticator", "Authenticator", AppResult.Outcome.LeftOut),
                onDismiss = {},
            )
        }
    }
}
