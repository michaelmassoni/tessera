package io.github.michaelmassoni.tessera.wallet.engine

import com.google.zxing.BarcodeFormat
import com.google.zxing.oned.UPCEReader
import io.github.michaelmassoni.tessera.core.barcode.Barcodes

/** Why a card can't be saved as it is (docs/wallet.md, Enter manually). */
sealed interface Problem {
    data object NoName : Problem

    data object NoNumber : Problem

    /** The type takes only digits. */
    data object DigitsOnly : Problem

    /** The type takes [lengths] digits (for example "12 or 13"). */
    data class Length(
        val lengths: List<Int>,
    ) : Problem

    data object OddDigits : Problem

    /** Some other reason ZXing won't draw it (too long, characters the type lacks). */
    data object CantDraw : Problem
}

object Check {
    private val lengths =
        mapOf(
            BarcodeFormat.EAN_13 to listOf(12, 13),
            BarcodeFormat.EAN_8 to listOf(7, 8),
            BarcodeFormat.UPC_A to listOf(11, 12),
            BarcodeFormat.UPC_E to listOf(7, 8),
        )

    /** What's wrong with the barcode part of a card ([number] as [format]), or null if it draws. */
    fun barcode(
        number: String,
        format: BarcodeFormat?,
    ): Problem? {
        if (number.isEmpty()) return Problem.NoNumber
        format ?: return null
        val digitsOnly = format in lengths || format == BarcodeFormat.ITF
        if (digitsOnly && !number.all { it in '0'..'9' }) return Problem.DigitsOnly
        lengths[format]?.let { if (number.length !in it) return Problem.Length(it) }
        if (format == BarcodeFormat.ITF && number.length % 2 != 0) return Problem.OddDigits
        return if (Barcodes.encode(number, format) == null) Problem.CantDraw else null
    }

    /**
     * [number] with the check digit an EAN or UPC number typed without one needs, so the number
     * shown matches the bars (ZXing adds it when drawing). Other numbers as they are.
     */
    fun complete(
        number: String,
        format: BarcodeFormat?,
    ): String {
        if (!number.all { it in '0'..'9' }) return number
        val body =
            when {
                format == BarcodeFormat.EAN_13 && number.length == 12 -> number

                format == BarcodeFormat.EAN_8 && number.length == 7 -> number

                format == BarcodeFormat.UPC_A && number.length == 11 -> number

                // UPC-E's check digit is the one of the UPC-A number it stands for.
                format == BarcodeFormat.UPC_E && number.length == 7 -> UPCEReader.convertUPCEtoUPCA(number + "0").take(11)

                else -> return number
            }
        return number + gtinCheck(body)
    }

    /** The GS1 check digit: weights 3 and 1 alternating from the right. */
    private fun gtinCheck(digits: String): Int {
        val sum = digits.reversed().withIndex().sumOf { (i, c) -> (c - '0') * if (i % 2 == 0) 3 else 1 }
        return (10 - sum % 10) % 10
    }

    fun card(card: Card): Problem? = if (card.name.isBlank()) Problem.NoName else barcode(card.number, card.format)
}
