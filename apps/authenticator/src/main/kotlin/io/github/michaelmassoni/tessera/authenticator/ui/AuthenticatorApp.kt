package io.github.michaelmassoni.tessera.authenticator.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.michaelmassoni.tessera.authenticator.R
import io.github.michaelmassoni.tessera.authenticator.data.VaultState
import io.github.michaelmassoni.tessera.authenticator.engine.Account
import io.github.michaelmassoni.tessera.core.barcode.ScannerSlot
import io.github.michaelmassoni.tessera.core.design.TesseraPageTransition
import kotlinx.coroutines.delay

/** What the screens ask for. */
interface AuthActions {
    /** Copies the code (marked sensitive). */
    fun copy(code: String)

    /** HOTP: moves the counter on, so a new code shows. */
    fun nextCode(account: Account)

    /** Adds what was scanned, typed or picked, saying so in a snackbar. */
    fun add(accounts: List<Account>)

    /** Saves an edited account. */
    fun save(account: Account)

    fun delete(account: Account)

    /** Opens the photo picker; its QR codes come back through [add]. */
    fun chooseScreenshot()

    fun openSettings()
}

/** The screens other than the list. */
sealed interface Screen {
    data object Accounts : Screen

    data object Scan : Screen

    data object Enter : Screen

    data class Edit(
        val id: String,
    ) : Screen
}

/**
 * The app: the accounts, and the screens that add or edit one. [microsoft] is raised (by the
 * activity, after a screenshot or link) to explain Microsoft's push QR codes.
 */
@Composable
fun AuthenticatorApp(
    state: VaultState,
    actions: AuthActions,
    snackbar: SnackbarHostState,
    scanner: @Composable (ScannerSlot) -> Unit,
    modifier: Modifier = Modifier,
    microsoft: Boolean = false,
    onMicrosoftSeen: () -> Unit = {},
    /** Bumped to open the scanner (the launcher shortcut). */
    scanRequests: Int = 0,
    /** A fixed time for previews; null follows the clock. */
    fixedNow: Long? = null,
) {
    var key by rememberSaveable { mutableStateOf(ACCOUNTS) }
    val screen: Screen =
        when {
            key == SCAN -> Screen.Scan
            key == ENTER -> Screen.Enter
            key.startsWith(EDIT) -> Screen.Edit(key.removePrefix(EDIT))
            else -> Screen.Accounts
        }

    fun go(to: Screen) {
        key =
            when (to) {
                Screen.Accounts -> ACCOUNTS
                Screen.Scan -> SCAN
                Screen.Enter -> ENTER
                is Screen.Edit -> EDIT + to.id
            }
    }
    LaunchedEffect(scanRequests) { if (scanRequests > 0) go(Screen.Scan) }
    var showMicrosoft by rememberSaveable { mutableStateOf(false) }
    val now = fixedNow ?: rememberNow()
    val accounts = (state as? VaultState.Ready)?.accounts.orEmpty()

    TesseraPageTransition(
        screen,
        depth = { if (it == Screen.Accounts) 0 else 1 },
        modifier = modifier,
        onBack = if (screen != Screen.Accounts) ({ go(Screen.Accounts) }) else null,
        label = "screen",
    ) { current ->
        when (current) {
            Screen.Accounts -> {
                AccountsScreen(
                    state = state,
                    now = now,
                    actions = actions,
                    snackbar = snackbar,
                    onScan = { go(Screen.Scan) },
                    onEnter = { go(Screen.Enter) },
                    onEdit = { go(Screen.Edit(it.id)) },
                )
            }

            Screen.Scan -> {
                ScanRoute(
                    scanner = scanner,
                    onAdd = {
                        actions.add(it)
                        go(Screen.Accounts)
                    },
                    onMicrosoft = {
                        showMicrosoft = true
                        go(Screen.Accounts)
                    },
                    onEnterKey = { go(Screen.Enter) },
                    onScreenshot = {
                        go(Screen.Accounts)
                        actions.chooseScreenshot()
                    },
                    onBack = { go(Screen.Accounts) },
                )
            }

            Screen.Enter -> {
                KeyScreen(
                    editing = null,
                    onSave = {
                        actions.add(listOf(it))
                        go(Screen.Accounts)
                    },
                    onBack = { go(Screen.Accounts) },
                )
            }

            is Screen.Edit -> {
                val account = accounts.firstOrNull { it.id == current.id }
                KeyScreen(
                    editing = account,
                    onSave = {
                        actions.save(it)
                        go(Screen.Accounts)
                    },
                    onBack = { go(Screen.Accounts) },
                )
            }
        }
    }

    if (showMicrosoft || microsoft) {
        MicrosoftDialog {
            showMicrosoft = false
            onMicrosoftSeen()
        }
    }
}

@Composable
internal fun MicrosoftDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.microsoft_title)) },
        text = { Text(stringResource(R.string.microsoft_text)) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ok)) } },
    )
}

private const val ACCOUNTS = "accounts"
private const val SCAN = "scan"
private const val ENTER = "enter"
private const val EDIT = "edit:"

/** The time, updated as each second starts. */
@Composable
private fun rememberNow(): Long {
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(1000 - System.currentTimeMillis() % 1000)
            value = System.currentTimeMillis()
        }
    }
    return now
}
