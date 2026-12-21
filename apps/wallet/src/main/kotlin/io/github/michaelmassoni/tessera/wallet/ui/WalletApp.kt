package io.github.michaelmassoni.tessera.wallet.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import io.github.michaelmassoni.tessera.core.barcode.Barcode
import io.github.michaelmassoni.tessera.core.barcode.DrawableFormats
import io.github.michaelmassoni.tessera.core.barcode.ScannerSlot
import io.github.michaelmassoni.tessera.core.design.TesseraPageTransition
import io.github.michaelmassoni.tessera.wallet.R
import io.github.michaelmassoni.tessera.wallet.engine.Card
import io.github.michaelmassoni.tessera.wallet.engine.Pictures

/** What the screens ask for. */
interface WalletActions {
    /** Adds a new card or replaces the one with its id. */
    fun save(card: Card)

    fun delete(card: Card)

    /** A card was opened: it moves up the list. */
    fun opened(card: Card)

    /** Adds passes from a link or file, and the pictures that came with them, saying so in a snackbar. */
    fun add(
        cards: List<Card>,
        pictures: Map<String, Pictures> = emptyMap(),
    )

    /** Reads an "Add to Google Wallet" link from the clipboard. */
    fun pasteLink()

    /** Opens the photo picker; its first barcode comes back as `picked`. */
    fun choosePicture()

    fun openSettings()

    fun copy(text: String)
}

/**
 * The app: the cards, a card, and the screens that add or edit one. On expanded widths the list
 * and the open card sit side by side. [picked] (a barcode from a chosen picture) opens a new card
 * with it; [incoming] (passes from a link or file) asks to add them.
 */
@Composable
fun WalletApp(
    cards: List<Card>?,
    actions: WalletActions,
    snackbar: SnackbarHostState,
    scanner: @Composable (ScannerSlot) -> Unit,
    brighten: Boolean,
    modifier: Modifier = Modifier,
    picked: Barcode? = null,
    onPickedSeen: () -> Unit = {},
    incoming: Incoming? = null,
    onIncomingSeen: () -> Unit = {},
    /** Bumped to open the scanner (the launcher shortcut). */
    scanRequests: Int = 0,
    initialKey: String = LIST,
) {
    var key by rememberSaveable { mutableStateOf(initialKey) }
    // A new card's barcode, from a scan or picture.
    var draftNumber by rememberSaveable { mutableStateOf("") }
    var draftFormat by rememberSaveable { mutableStateOf<String?>(BarcodeFormat.CODE_128.name) }
    val query = rememberTextFieldState()
    val all = cards.orEmpty()

    fun go(to: String) {
        key = to
    }

    fun startNew(code: Barcode?) {
        draftNumber = code?.text.orEmpty()
        draftFormat = if (code == null) BarcodeFormat.CODE_128.name else code.format.takeIf { it in DrawableFormats }?.name
        go(NEW)
    }

    fun open(card: Card) {
        actions.opened(card)
        go(CARD + card.id)
    }

    LaunchedEffect(scanRequests) { if (scanRequests > 0) go(SCAN) }
    LaunchedEffect(picked) {
        picked?.let {
            startNew(it)
            onPickedSeen()
        }
    }

    val openCard = key.takeIf { it.startsWith(CARD) }?.removePrefix(CARD)?.let { id -> all.firstOrNull { it.id == id } }
    // A card deleted (or not yet read) shows the list.
    if (key.startsWith(CARD) && cards != null && openCard == null) key = LIST

    fun onAdd(way: AddWay) =
        when (way) {
            AddWay.Scan -> go(SCAN)
            AddWay.Picture -> actions.choosePicture()
            AddWay.Manual -> startNew(null)
            AddWay.PasteLink -> actions.pasteLink()
        }

    @Composable
    fun List(
        selected: String?,
        listModifier: Modifier = Modifier,
    ) = CardsScreen(
        cards = cards,
        snackbar = snackbar,
        onOpen = ::open,
        onAdd = ::onAdd,
        onSettings = actions::openSettings,
        query = query,
        selected = selected,
        modifier = listModifier,
    )

    @Composable
    fun Card(
        card: Card,
        back: Boolean,
        cardModifier: Modifier = Modifier,
    ) = CardScreen(
        card = card,
        brighten = brighten,
        onBack = if (back) ({ go(LIST) }) else null,
        onEdit = { go(EDIT + card.id) },
        onStar = { actions.save(card.copy(starred = it)) },
        onDelete = {
            actions.delete(card)
            go(LIST)
        },
        onCopy = actions::copy,
        modifier = cardModifier,
    )

    BoxWithConstraints(modifier) {
        val width = maxWidth
        val wide = width >= 840.dp
        val showsList = key == LIST || key.startsWith(CARD)
        if (wide && showsList) {
            Row {
                List(openCard?.id, Modifier.width(maxOf(360.dp, width * 0.4f)).fillMaxHeight())
                VerticalDivider()
                if (openCard != null) {
                    Card(openCard, back = false)
                } else {
                    Message(stringResource(R.string.choose_card), null)
                }
            }
        } else {
            TesseraPageTransition(
                key,
                depth = ::walletDepth,
                onBack = if (key != LIST) ({ go(if (key.startsWith(EDIT)) CARD + key.removePrefix(EDIT) else LIST) }) else null,
                label = "screen",
            ) { current ->
                when {
                    current == SCAN -> {
                        ScanRoute(
                            scanner = scanner,
                            onCode = ::startNew,
                            onPicture = {
                                go(LIST)
                                actions.choosePicture()
                            },
                            onManual = { startNew(null) },
                            onBack = { go(LIST) },
                        )
                    }

                    current == NEW -> {
                        EditScreen(
                            initial =
                                Card(
                                    id = Card.newId(),
                                    name = "",
                                    number = draftNumber,
                                    format = draftFormat?.let { BarcodeFormat.valueOf(it) },
                                    addedAt = System.currentTimeMillis(),
                                ),
                            isNew = true,
                            onSave = {
                                actions.save(it.copy(lastUsed = System.currentTimeMillis()))
                                go(CARD + it.id)
                            },
                            onBack = { go(LIST) },
                        )
                    }

                    current.startsWith(EDIT) -> {
                        val card = all.firstOrNull { it.id == current.removePrefix(EDIT) }
                        if (card != null) {
                            EditScreen(
                                initial = card,
                                isNew = false,
                                onSave = {
                                    actions.save(it)
                                    go(CARD + it.id)
                                },
                                onBack = { go(CARD + card.id) },
                            )
                        }
                    }

                    current.startsWith(CARD) -> {
                        all.firstOrNull { it.id == current.removePrefix(CARD) }?.let { Card(it, back = true) }
                    }

                    else -> {
                        List(null)
                    }
                }
            }
        }
    }

    incoming?.let {
        IncomingDialog(
            incoming = it,
            onAdd = { list ->
                actions.add(list, it.pictures)
                onIncomingSeen()
            },
            onDismiss = onIncomingSeen,
        )
    }
}

// How deep a screen is, for which way it slides: the list, then a card (or adding one), then its editor.
internal fun walletDepth(key: String): Int =
    when {
        key == LIST -> 0
        key.startsWith(EDIT) -> 2
        else -> 1
    }

internal const val LIST = "list"
internal const val SCAN = "scan"
internal const val NEW = "new"
internal const val CARD = "card:"
internal const val EDIT = "edit:"
