package io.github.michaelmassoni.tessera.authenticator.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.multi.qrcode.QRCodeMultiReader
import com.google.zxing.qrcode.QRCodeReader

/** Reads QR codes with ZXing: from camera frames as they arrive, or from a picture. */
object QrReader {
    private val hints = mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE))
    private val harder = hints + (DecodeHintType.TRY_HARDER to true)

    /** Every QR code in the picture at [uri] (a screenshot); empty if none, or it won't open. */
    fun fromImage(
        context: Context,
        uri: Uri,
    ): List<String> {
        val bitmap =
            runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                    // Software, so its pixels can be read; big photos scaled down (QR codes survive it).
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val longest = maxOf(info.size.width, info.size.height)
                    if (longest > MAX_SIDE) decoder.setTargetSampleSize((longest + MAX_SIDE - 1) / MAX_SIDE)
                }
            }.getOrNull() ?: return emptyList()
        return fromBitmap(bitmap)
    }

    fun fromBitmap(bitmap: Bitmap): List<String> {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val source = RGBLuminanceSource(bitmap.width, bitmap.height, pixels)
        return decodeAll(source).ifEmpty { decodeAll(source.invert()) }
    }

    private fun decodeAll(source: LuminanceSource): List<String> =
        try {
            QRCodeMultiReader().decodeMultiple(BinaryBitmap(HybridBinarizer(source)), harder).map { it.text }.distinct()
        } catch (_: ReaderException) {
            emptyList()
        }

    /** Reads each camera frame's brightness plane; [onCode] gets each code's text (on the analysis thread). */
    class Analyzer(
        private val onCode: (String) -> Unit,
    ) : ImageAnalysis.Analyzer {
        private val reader = QRCodeReader()
        private var buffer = ByteArray(0)

        override fun analyze(image: ImageProxy) {
            image.use {
                val plane = it.planes[0]
                val data = plane.buffer
                val size = data.remaining()
                if (buffer.size != size) buffer = ByteArray(size)
                data.get(buffer)
                val source = PlanarYUVLuminanceSource(buffer, plane.rowStride, it.height, 0, 0, it.width, it.height, false)
                val text =
                    decode(source) ?: decode(source.invert())
                text?.let(onCode)
            }
        }

        private fun decode(source: LuminanceSource): String? =
            try {
                reader.decode(BinaryBitmap(HybridBinarizer(source)), hints).text
            } catch (_: ReaderException) {
                null
            } finally {
                reader.reset()
            }
    }

    private const val MAX_SIDE = 2048
}
