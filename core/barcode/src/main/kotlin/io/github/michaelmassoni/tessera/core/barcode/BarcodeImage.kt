package io.github.michaelmassoni.tessera.core.barcode

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatWriter
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlin.math.floor

/** Barcodes drawn with ZXing. */
object Barcodes {
    /**
     * The code's modules (no quiet zone: [BarcodeImage]'s padded ground is it), or null if [text]
     * can't be drawn as [format] (too long, or not digits an EAN or UPC needs).
     */
    fun encode(
        text: String,
        format: BarcodeFormat,
    ): BitMatrix? =
        runCatching {
            val hints =
                buildMap<EncodeHintType, Any> {
                    put(EncodeHintType.CHARACTER_SET, "UTF-8")
                    put(EncodeHintType.MARGIN, 0)
                    if (format == BarcodeFormat.QR_CODE) put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M)
                }
            MultiFormatWriter().encode(text, format, 0, 0, hints)
        }.getOrNull()

    /** Bar codes (one row of bars) as opposed to square or stacked ones. */
    fun isLinear(matrix: BitMatrix): Boolean = matrix.height == 1
}

/** The colours a barcode is drawn in: dark on light, as scanners need, whatever the theme. */
class BarcodeColors(
    val ground: Color,
    val ink: Color,
)

/** Light ground in a light theme; in a dark theme the code sits on the inverse surface. */
@Composable
fun barcodeColors(): BarcodeColors {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.surface.luminance() < 0.5f
    return if (dark) {
        BarcodeColors(scheme.inverseSurface, scheme.inverseOnSurface)
    } else {
        BarcodeColors(scheme.surfaceContainerLowest, scheme.onSurface)
    }
}

/**
 * [matrix] drawn on its ground, as wide as it may be. Square and stacked codes keep their shape;
 * bar codes are [barHeight] tall with a wider quiet zone at the sides.
 */
@Composable
fun BarcodeImage(
    matrix: BitMatrix,
    description: String,
    modifier: Modifier = Modifier,
    colors: BarcodeColors = barcodeColors(),
    barHeight: Dp = 120.dp,
) {
    val linear = Barcodes.isLinear(matrix)
    Box(
        modifier
            .background(colors.ground, MaterialTheme.shapes.large)
            .padding(horizontal = if (linear) 24.dp else 16.dp, vertical = 16.dp)
            .semantics { contentDescription = description },
    ) {
        val shape =
            if (linear) {
                Modifier.fillMaxWidth().height(barHeight)
            } else {
                Modifier.fillMaxWidth().aspectRatio(matrix.width.toFloat() / matrix.height)
            }
        Canvas(shape) {
            val cellW = size.width / matrix.width
            val cellH = size.height / matrix.height

            // Edges snapped to whole pixels and dark runs drawn as one: no anti-aliased seams between modules.
            fun px(
                i: Int,
                cell: Float,
            ) = floor(i * cell)
            for (y in 0 until matrix.height) {
                val top = px(y, cellH)
                val bottom = px(y + 1, cellH)
                var x = 0
                while (x < matrix.width) {
                    if (!matrix[x, y]) {
                        x++
                        continue
                    }
                    val start = x
                    while (x < matrix.width && matrix[x, y]) x++
                    val left = px(start, cellW)
                    drawRect(colors.ink, Offset(left, top), Size(px(x, cellW) - left, bottom - top))
                }
            }
        }
    }
}
