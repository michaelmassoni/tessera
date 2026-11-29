package io.github.michaelmassoni.tessera.wallet.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import com.google.zxing.BarcodeFormat
import io.github.michaelmassoni.tessera.core.settings.ColorMath
import io.github.michaelmassoni.tessera.wallet.R
import io.github.michaelmassoni.tessera.wallet.engine.Card
import io.github.michaelmassoni.tessera.wallet.engine.Detail
import io.github.michaelmassoni.tessera.wallet.engine.Field
import io.github.michaelmassoni.tessera.wallet.engine.Problem
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.absoluteValue

/** The barcode types offered when editing, most common first; null is No barcode. */
internal val FormatChoices: List<BarcodeFormat?> =
    listOf(
        BarcodeFormat.CODE_128,
        BarcodeFormat.QR_CODE,
        BarcodeFormat.EAN_13,
        BarcodeFormat.EAN_8,
        BarcodeFormat.UPC_A,
        BarcodeFormat.UPC_E,
        BarcodeFormat.CODE_39,
        BarcodeFormat.CODE_93,
        BarcodeFormat.CODABAR,
        BarcodeFormat.ITF,
        BarcodeFormat.PDF_417,
        BarcodeFormat.AZTEC,
        BarcodeFormat.DATA_MATRIX,
        null,
    )

@Composable
@ReadOnlyComposable
internal fun formatName(format: BarcodeFormat?): String =
    stringResource(
        when (format) {
            null -> R.string.format_none
            BarcodeFormat.QR_CODE -> R.string.format_qr
            BarcodeFormat.AZTEC -> R.string.format_aztec
            BarcodeFormat.DATA_MATRIX -> R.string.format_data_matrix
            BarcodeFormat.PDF_417 -> R.string.format_pdf417
            BarcodeFormat.CODE_128 -> R.string.format_code128
            BarcodeFormat.CODE_39 -> R.string.format_code39
            BarcodeFormat.CODE_93 -> R.string.format_code93
            BarcodeFormat.CODABAR -> R.string.format_codabar
            BarcodeFormat.EAN_13 -> R.string.format_ean13
            BarcodeFormat.EAN_8 -> R.string.format_ean8
            BarcodeFormat.UPC_A -> R.string.format_upca
            BarcodeFormat.UPC_E -> R.string.format_upce
            BarcodeFormat.ITF -> R.string.format_itf
            else -> R.string.format_none
        },
    )

@Composable
@ReadOnlyComposable
internal fun fieldName(field: Field): String =
    stringResource(
        when (field) {
            Field.Member -> R.string.field_member
            Field.Points -> R.string.field_points
            Field.Balance -> R.string.field_balance
            Field.CardNumber -> R.string.field_card_number
            Field.Pin -> R.string.field_pin
            Field.Provider -> R.string.field_provider
            Field.Venue -> R.string.field_venue
            Field.Section -> R.string.field_section
            Field.Row -> R.string.field_row
            Field.Seat -> R.string.field_seat
            Field.Gate -> R.string.field_gate
            Field.Holder -> R.string.field_holder
            Field.Passenger -> R.string.field_passenger
            Field.Boarding -> R.string.field_boarding
            Field.Confirmation -> R.string.field_confirmation
            Field.From -> R.string.field_from
            Field.To -> R.string.field_to
        },
    )

@Composable
@ReadOnlyComposable
internal fun detailLabel(detail: Detail): String = detail.field?.let { fieldName(it) } ?: detail.label

@Composable
@ReadOnlyComposable
internal fun problemText(
    problem: Problem,
    format: BarcodeFormat?,
): String =
    when (problem) {
        Problem.NoName -> stringResource(R.string.problem_no_name)
        Problem.NoNumber -> stringResource(R.string.problem_no_number)
        Problem.DigitsOnly -> stringResource(R.string.problem_digits, formatName(format))
        is Problem.Length -> stringResource(R.string.problem_length, formatName(format), problem.lengths.first(), problem.lengths.last())
        Problem.OddDigits -> stringResource(R.string.problem_odd, formatName(format))
        Problem.CantDraw -> stringResource(R.string.problem_cant_draw, formatName(format))
    }

/** A card's colours: its own, with black or white text, whichever reads better; else one of the theme's, by name. */
internal class CardColors(
    val container: Color,
    val content: Color,
)

@Composable
@ReadOnlyComposable
internal fun cardColors(card: Card): CardColors {
    card.color?.let { argb ->
        val opaque = argb or OPAQUE
        // A pass's own colour is the issuer's brand (docs/decisions.md): text in whichever of black or white reads.
        val dark = ColorMath.contrast(opaque, BLACK) >= ColorMath.contrast(opaque, WHITE)
        return CardColors(Color(opaque), if (dark) Color(BLACK) else Color(WHITE))
    }
    val scheme = MaterialTheme.colorScheme
    val options =
        listOf(
            CardColors(scheme.primaryContainer, scheme.onPrimaryContainer),
            CardColors(scheme.secondaryContainer, scheme.onSecondaryContainer),
            CardColors(scheme.tertiaryContainer, scheme.onTertiaryContainer),
            CardColors(scheme.surfaceContainerHighest, scheme.onSurface),
        )
    return options[
        card.name
            .trim()
            .lowercase()
            .hashCode()
            .absoluteValue % options.size,
    ]
}

/** The last characters of a number, as the grid shows it ("•••• 4321"). */
internal fun lastDigits(number: String): String {
    val compact = number.filterNot { it.isWhitespace() }
    return if (compact.length <= SHOWN_DIGITS + 2) compact else "•••• " + compact.takeLast(SHOWN_DIGITS)
}

internal fun formatDate(epochDay: Long): String =
    LocalDate.ofEpochDay(epochDay).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

private const val SHOWN_DIGITS = 4
private const val OPAQUE = 0xFF000000.toInt()
private const val BLACK = 0xFF000000.toInt()
private const val WHITE = 0xFFFFFFFF.toInt()
