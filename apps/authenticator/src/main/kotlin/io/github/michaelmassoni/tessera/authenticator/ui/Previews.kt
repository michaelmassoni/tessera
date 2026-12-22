package io.github.michaelmassoni.tessera.authenticator.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import io.github.michaelmassoni.tessera.authenticator.data.VaultState
import io.github.michaelmassoni.tessera.authenticator.engine.Account
import io.github.michaelmassoni.tessera.authenticator.engine.Base32
import io.github.michaelmassoni.tessera.authenticator.engine.OtpType
import io.github.michaelmassoni.tessera.core.design.TesseraPreviews
import io.github.michaelmassoni.tessera.core.design.TesseraTheme
import io.github.michaelmassoni.tessera.core.settings.LockScreen

/** 2026-11-29 10:00:10 UTC: 20 seconds left on 30-second codes. */
private const val NOW = 1_795_946_410_000L

private fun account(
    id: String,
    issuer: String,
    name: String,
    type: OtpType = OtpType.Totp,
    digits: Int = 6,
) = Account(id, issuer, name, Base32.decode("JBSWY3DPEHPK3PX$id")!!, type = type, digits = digits)

private val sample =
    listOf(
        account("A", "GitHub", "mmassoni"),
        account("B", "Proton", "me@proton.me"),
        account("C", "Nextcloud", "michael", digits = 8),
        account("D", "Steam", "player_one", type = OtpType.Steam),
        account("E", "Bank", "Online banking", type = OtpType.Hotp),
        account("F", "", "server.local"),
    )

private object NoActions : AuthActions {
    override fun copy(code: String) = Unit

    override fun nextCode(account: Account) = Unit

    override fun add(accounts: List<Account>) = Unit

    override fun save(account: Account) = Unit

    override fun delete(account: Account) = Unit

    override fun chooseScreenshot() = Unit

    override fun openSettings() = Unit
}

@Composable
private fun Accounts(
    state: VaultState,
    menuOpen: Boolean = false,
) {
    TesseraTheme(dynamicColor = false) {
        AccountsScreen(
            state = state,
            now = NOW,
            actions = NoActions,
            snackbar = remember { SnackbarHostState() },
            onScan = {},
            onEnter = {},
            onEdit = {},
            menuOpen = menuOpen,
        )
    }
}

@TesseraPreviews
@Composable
private fun AccountsPreview() = Accounts(VaultState.Ready(sample))

@TesseraPreviews
@Composable
private fun AccountsEmptyPreview() = Accounts(VaultState.Ready(emptyList()))

@Preview
@Composable
private fun AddMenuPreview() = Accounts(VaultState.Ready(sample.take(2)), menuOpen = true)

@Preview
@Composable
private fun UnreadablePreview() = Accounts(VaultState.Unreadable)

@Composable
private fun Scan(
    granted: Boolean,
    progress: Pair<Int, Int>? = null,
) {
    TesseraTheme(dynamicColor = false) {
        ScanScreen(
            granted = granted,
            progress = progress,
            problem = 0,
            onAllow = {},
            onEnterKey = {},
            onScreenshot = {},
            onBack = {},
            onCode = {},
            viewfinder = { Box(it.modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest)) },
        )
    }
}

@TesseraPreviews
@Composable
private fun ScanPreview() = Scan(granted = true)

@Preview
@Composable
private fun ScanTransferPreview() = Scan(granted = true, progress = 1 to 3)

@Preview
@Composable
private fun ScanNoCameraPreview() = Scan(granted = false)

@TesseraPreviews
@Composable
private fun EnterKeyPreview() {
    TesseraTheme(dynamicColor = false) {
        KeyScreen(editing = null, onSave = {}, onBack = {}, advancedOpen = true)
    }
}

@Preview
@Composable
private fun EditPreview() {
    TesseraTheme(dynamicColor = false) {
        KeyScreen(editing = sample[0], onSave = {}, onBack = {})
    }
}

@TesseraPreviews
@Composable
private fun LockPreview() {
    TesseraTheme(dynamicColor = false) { LockScreen(appName = "Authenticator", onUnlock = {}) }
}

@Preview
@Composable
private fun MicrosoftPreview() {
    TesseraTheme(dynamicColor = false) { MicrosoftDialog {} }
}

@Preview
@Composable
private fun QrPreview() {
    TesseraTheme(dynamicColor = false) {
        QrCodeDialog("GitHub", "otpauth://totp/GitHub:mmassoni?secret=JBSWY3DPEHPK3PXP&issuer=GitHub") {}
    }
}
