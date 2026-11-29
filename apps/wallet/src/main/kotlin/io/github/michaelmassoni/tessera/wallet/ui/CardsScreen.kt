package io.github.michaelmassoni.tessera.wallet.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.ToggleFloatingActionButtonDefaults.animateIcon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.core.design.TesseraSearchTopBar
import io.github.michaelmassoni.tessera.wallet.R
import io.github.michaelmassoni.tessera.wallet.engine.Card
import io.github.michaelmassoni.tessera.wallet.engine.Cards
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** The ways to add a card (the add menu, and the empty list). */
internal enum class AddWay { Scan, Picture, Manual, PasteLink }

/** The cards (docs/wallet.md, Cards). [cards] is null until they're read. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun CardsScreen(
    cards: List<Card>?,
    snackbar: SnackbarHostState,
    onOpen: (Card) -> Unit,
    onAdd: (AddWay) -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
    query: TextFieldState = rememberTextFieldState(),
    selected: String? = null,
    menuOpen: Boolean = false,
) {
    var fabOpen by rememberSaveable { mutableStateOf(menuOpen) }
    val shown = cards?.let { Cards.search(Cards.sorted(it), query.text.toString()) }

    Scaffold(
        modifier = modifier,
        topBar = {
            TesseraSearchTopBar(
                text = query,
                placeholder = stringResource(R.string.search_hint),
                action = {
                    IconButton(onClick = onSettings) {
                        Icon(painterResource(DesignR.drawable.ic_settings), stringResource(R.string.settings))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            if (cards != null) {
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
                                contentDescription = stringResource(if (fabOpen) R.string.close_menu else R.string.add_card),
                                modifier = Modifier.animateIcon({ checkedProgress }),
                            )
                        }
                    },
                ) {
                    for (way in AddWay.entries) {
                        FloatingActionButtonMenuItem(
                            onClick = {
                                fabOpen = false
                                onAdd(way)
                            },
                            text = { Text(addWayLabel(way)) },
                            icon = { Icon(painterResource(addWayIcon(way)), null) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        when {
            shown == null -> {
                Box(Modifier.fillMaxSize().padding(padding))
            }

            cards.isEmpty() -> {
                Message(stringResource(R.string.empty_title), stringResource(R.string.empty_text), Modifier.padding(padding))
            }

            shown.isEmpty() -> {
                Message(stringResource(R.string.no_matches), null, Modifier.padding(padding))
            }

            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 160.dp),
                    contentPadding =
                        PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = padding.calculateTopPadding() + 8.dp,
                            bottom = padding.calculateBottomPadding() + 96.dp,
                        ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(shown, key = { it.id }) { card ->
                        CardTile(card, selected = card.id == selected, onClick = { onOpen(card) })
                    }
                }
            }
        }
    }
}

@Composable
internal fun addWayLabel(way: AddWay): String =
    stringResource(
        when (way) {
            AddWay.Scan -> R.string.scan_barcode
            AddWay.Picture -> R.string.choose_picture
            AddWay.Manual -> R.string.enter_manually
            AddWay.PasteLink -> R.string.paste_link
        },
    )

internal fun addWayIcon(way: AddWay): Int =
    when (way) {
        AddWay.Scan -> R.drawable.ic_barcode_scanner
        AddWay.Picture -> DesignR.drawable.ic_image
        AddWay.Manual -> DesignR.drawable.ic_keyboard
        AddWay.PasteLink -> DesignR.drawable.ic_content_paste
    }

/** One card in the grid, card-shaped: its colour, name and the end of its number. */
@Composable
internal fun CardTile(
    card: Card,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
) {
    val colors = cardColors(card)
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = colors.container,
        contentColor = colors.content,
        border =
            if (selected) {
                androidx.compose.foundation.BorderStroke(3.dp, MaterialTheme.colorScheme.primary)
            } else {
                androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            },
        modifier = modifier.fillMaxWidth().aspectRatio(CARD_RATIO),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                rememberPicture(card.logo)?.let { LogoBadge(it, Modifier.padding(end = 12.dp)) }
                Text(
                    card.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (card.starred) {
                    Icon(
                        painterResource(DesignR.drawable.ic_star_filled),
                        stringResource(R.string.starred),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Text(
                lastDigits(card.displayNumber),
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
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
        Icon(painterResource(R.drawable.ic_credit_card), null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(48.dp))
        Spacer(Modifier.height(16.dp))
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

/** A bank card's shape (ISO/IEC 7810 ID-1). */
internal const val CARD_RATIO = 1.586f
