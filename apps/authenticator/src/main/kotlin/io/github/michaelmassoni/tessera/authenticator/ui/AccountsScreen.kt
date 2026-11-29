package io.github.michaelmassoni.tessera.authenticator.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.ToggleFloatingActionButtonDefaults.animateIcon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.authenticator.R
import io.github.michaelmassoni.tessera.authenticator.data.VaultState
import io.github.michaelmassoni.tessera.authenticator.engine.Account
import io.github.michaelmassoni.tessera.authenticator.engine.Accounts
import io.github.michaelmassoni.tessera.authenticator.engine.Otp
import io.github.michaelmassoni.tessera.authenticator.engine.OtpType
import io.github.michaelmassoni.tessera.authenticator.engine.OtpUri
import io.github.michaelmassoni.tessera.core.design.TesseraSearchTopBar
import io.github.michaelmassoni.tessera.core.barcode.R as BarcodeR
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** The accounts and their codes (docs/authenticator.md, Accounts). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AccountsScreen(
    state: VaultState,
    now: Long,
    actions: AuthActions,
    snackbar: SnackbarHostState,
    onScan: () -> Unit,
    onEnter: () -> Unit,
    onEdit: (Account) -> Unit,
    modifier: Modifier = Modifier,
    menuOpen: Boolean = false,
) {
    val query = rememberTextFieldState()
    var fabOpen by rememberSaveable { mutableStateOf(menuOpen) }
    var sheetFor by remember { mutableStateOf<Account?>(null) }
    var deleting by remember { mutableStateOf<Account?>(null) }
    var showQr by remember { mutableStateOf<Account?>(null) }
    val all = (state as? VaultState.Ready)?.accounts
    val shown = all?.let { Accounts.search(Accounts.sorted(it), query.text.toString()) }

    Scaffold(
        modifier = modifier,
        topBar = {
            TesseraSearchTopBar(
                text = query,
                placeholder = stringResource(R.string.search_hint),
                action = {
                    IconButton(onClick = actions::openSettings) {
                        Icon(painterResource(DesignR.drawable.ic_settings), stringResource(R.string.settings))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            if (state is VaultState.Ready) {
                FloatingActionButtonMenu(
                    expanded = fabOpen,
                    button = {
                        ToggleFloatingActionButton(
                            checked = fabOpen,
                            onCheckedChange = { fabOpen = it },
                            modifier = Modifier.semantics { traversalIndex = -1f },
                        ) {
                            Icon(
                                painter =
                                    painterResource(
                                        if (checkedProgress >
                                            0.5f
                                        ) {
                                            DesignR.drawable.ic_close
                                        } else {
                                            DesignR.drawable.ic_add
                                        },
                                    ),
                                contentDescription = stringResource(if (fabOpen) R.string.close_menu else R.string.add_account),
                                modifier = Modifier.animateIcon({ checkedProgress }),
                            )
                        }
                    },
                ) {
                    FloatingActionButtonMenuItem(
                        onClick = {
                            fabOpen = false
                            onScan()
                        },
                        text = { Text(stringResource(R.string.scan_qr)) },
                        icon = { Icon(painterResource(BarcodeR.drawable.ic_qr_code_scanner), null) },
                    )
                    FloatingActionButtonMenuItem(
                        onClick = {
                            fabOpen = false
                            actions.chooseScreenshot()
                        },
                        text = { Text(stringResource(R.string.choose_screenshot)) },
                        icon = { Icon(painterResource(DesignR.drawable.ic_image), null) },
                    )
                    FloatingActionButtonMenuItem(
                        onClick = {
                            fabOpen = false
                            onEnter()
                        },
                        text = { Text(stringResource(R.string.enter_key)) },
                        icon = { Icon(painterResource(R.drawable.ic_key), null) },
                    )
                }
            }
        },
    ) { padding ->
        when {
            state == VaultState.Unreadable -> {
                Message(stringResource(R.string.unreadable_title), stringResource(R.string.unreadable_text), Modifier.padding(padding))
            }

            shown == null -> {
                Box(Modifier.fillMaxSize().padding(padding))
            }

            all.isEmpty() -> {
                Message(stringResource(R.string.empty_title), stringResource(R.string.empty_text), Modifier.padding(padding))
            }

            shown.isEmpty() -> {
                Message(stringResource(R.string.no_matches), null, Modifier.padding(padding))
            }

            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 340.dp),
                    contentPadding =
                        PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = padding.calculateTopPadding() + 8.dp,
                            bottom =
                                padding.calculateBottomPadding() + 96.dp,
                        ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(shown, key = { it.id }) { account ->
                        AccountCard(
                            account = account,
                            now = now,
                            onCopy = actions::copy,
                            onNext = { actions.nextCode(account) },
                            onMore = { sheetFor = account },
                        )
                    }
                }
            }
        }
    }

    sheetFor?.let { account ->
        AccountSheet(
            account = account,
            onDismiss = { sheetFor = null },
            onEdit = {
                sheetFor = null
                onEdit(account)
            },
            onQr = {
                sheetFor = null
                showQr = account
            },
            onDelete = {
                sheetFor = null
                deleting = account
            },
        )
    }
    deleting?.let { account ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.delete_title, account.title)) },
            text = { Text(stringResource(R.string.delete_text)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    actions.delete(account)
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    showQr?.let { account ->
        QrCodeDialog(account.title, OtpUri.format(account)) { showQr = null }
    }
}

/** One account: its names, its code and the time left. Tap copies; long-press for more. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AccountCard(
    account: Account,
    now: Long,
    onCopy: (String) -> Unit,
    onNext: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hotp = account.type == OtpType.Hotp
    val code = remember(account, if (hotp) 0 else Otp.step(now, account.period)) { Otp.code(account, now) }
    val left = Otp.secondsLeft(now, account.period)
    val urgent = !hotp && left <= URGENT_SECONDS
    val scheme = MaterialTheme.colorScheme
    val spoken = stringResource(R.string.code_for_talkback, code.toCharArray().joinToString(" "))
    Surface(
        shape = MaterialTheme.shapes.large,
        color = scheme.surfaceContainer,
        modifier =
            modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClickLabel = stringResource(R.string.copy_code),
                    onLongClickLabel = stringResource(R.string.more_options),
                    onLongClick = onMore,
                    onClick = { onCopy(code) },
                ),
    ) {
        Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(account.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (account.subtitle.isNotBlank()) {
                    Text(
                        account.subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    Otp.grouped(code),
                    style = MaterialTheme.typography.displaySmall.copy(fontFamily = FontFamily.Monospace),
                    color = if (urgent) scheme.error else scheme.primary,
                    modifier = Modifier.semantics { contentDescription = spoken },
                )
            }
            Spacer(Modifier.width(8.dp))
            if (hotp) {
                IconButton(onClick = onNext) {
                    Icon(painterResource(R.drawable.ic_refresh), stringResource(R.string.next_code))
                }
            } else {
                val description = pluralStringResource(R.plurals.seconds_left, left, left)
                Box(Modifier.size(48.dp).semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        progress = { left / account.period.toFloat() },
                        color = if (urgent) scheme.error else scheme.primary,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AccountSheet(
    account: Account,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onQr: () -> Unit,
    onDelete: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            account.title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        SheetItem(DesignR.drawable.ic_edit, stringResource(R.string.edit), onEdit)
        SheetItem(R.drawable.ic_qr_code, stringResource(R.string.show_qr), onQr)
        SheetItem(DesignR.drawable.ic_delete, stringResource(R.string.delete), onDelete)
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun SheetItem(
    icon: Int,
    text: String,
    onClick: () -> Unit,
) {
    ListItem(
        onClick = onClick,
        leadingContent = { Icon(painterResource(icon), null) },
        // On the sheet's own colour, not a list item's surface.
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    ) { Text(text) }
}

@Composable
internal fun Message(
    title: String,
    text: String?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        if (text != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                text,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

private const val URGENT_SECONDS = 5
