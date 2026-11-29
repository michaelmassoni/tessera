package io.github.michaelmassoni.tessera.wallet.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.tooling.preview.Preview
import com.google.zxing.BarcodeFormat
import io.github.michaelmassoni.tessera.core.design.TesseraPreviews
import io.github.michaelmassoni.tessera.core.design.TesseraTheme
import io.github.michaelmassoni.tessera.wallet.engine.Card
import io.github.michaelmassoni.tessera.wallet.engine.Detail
import io.github.michaelmassoni.tessera.wallet.engine.Field
import io.github.michaelmassoni.tessera.wallet.engine.Pictures

private val sample =
    listOf(
        Card("a", "Corner Grocer Rewards", "6014352900123456", BarcodeFormat.CODE_128, shown = "6014 3529 0012 3456", starred = true),
        Card("b", "City Library", "L0042817", BarcodeFormat.CODE_39),
        Card("c", "Riverside Gym", "GYM-77310", BarcodeFormat.QR_CODE, color = 0xFF1B5E20.toInt()),
        Card("d", "Bookshop gift card", "9310000123458", BarcodeFormat.EAN_13, color = 0xFFFFC107.toInt()),
        Card("e", "Coffee club", "88213", null),
        Card(
            "f",
            "Harbour Cinema",
            "TICKET-4821-F7",
            BarcodeFormat.AZTEC,
            color = 0xFF311B92.toInt(),
            expiry = 20_811,
            details = listOf(Detail("Film", "The Long Night"), Detail("", "F7", Field.Seat), Detail("", "3", Field.Gate)),
        ),
    )

private object NoActions : WalletActions {
    override fun save(card: Card) = Unit

    override fun delete(card: Card) = Unit

    override fun opened(card: Card) = Unit

    override fun add(
        cards: List<Card>,
        pictures: Map<String, Pictures>,
    ) = Unit

    override fun choosePicture() = Unit

    override fun pasteLink() = Unit

    override fun openSettings() = Unit

    override fun copy(text: String) = Unit
}

@Composable
private fun App(
    cards: List<Card>?,
    key: String = LIST,
    incoming: Incoming? = null,
) {
    TesseraTheme(dynamicColor = false) {
        WalletApp(
            cards = cards,
            actions = NoActions,
            snackbar = remember { SnackbarHostState() },
            scanner = { Box(it.modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest)) },
            brighten = false,
            incoming = incoming,
            initialKey = key,
        )
    }
}

@TesseraPreviews
@Composable
private fun CardsPreview() = App(sample)

@TesseraPreviews
@Composable
private fun EmptyPreview() = App(emptyList())

@Preview
@Composable
private fun AddMenuPreview() {
    TesseraTheme(dynamicColor = false) {
        CardsScreen(sample.take(2), remember { SnackbarHostState() }, {}, {}, {}, menuOpen = true)
    }
}

@TesseraPreviews
@Composable
private fun CardPreview() = App(sample, CARD + "a")

@Preview
@Composable
private fun TicketPreview() = App(sample, CARD + "f")

@Preview
@Composable
private fun NoBarcodePreview() = App(sample, CARD + "e")

@TesseraPreviews
@Composable
private fun EditPreview() = App(sample, EDIT + "d")

@Preview
@Composable
private fun NewPreview() = App(sample, NEW)

@TesseraPreviews
@Composable
private fun ScanPreview() {
    TesseraTheme(dynamicColor = false) {
        ScanScreen(
            granted = true,
            onAllow = {},
            onCode = {},
            onPicture = {},
            onManual = {},
            onBack = {},
            viewfinder = { Box(it.modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest)) },
        )
    }
}

@Preview
@Composable
private fun ScanNoCameraPreview() {
    TesseraTheme(dynamicColor = false) {
        ScanScreen(granted = false, onAllow = {}, onCode = {}, onPicture = {}, onManual = {}, onBack = {}, viewfinder = {})
    }
}

@Preview
@Composable
private fun IncomingPreview() = App(sample, incoming = Incoming(sample.takeLast(2), onServer = 1))

@Preview
@Composable
private fun OnServerPreview() = App(sample, incoming = Incoming(emptyList(), onServer = 1))
