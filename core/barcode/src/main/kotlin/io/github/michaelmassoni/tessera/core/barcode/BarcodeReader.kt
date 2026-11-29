package io.github.michaelmassoni.tessera.core.barcode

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
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.multi.GenericMultipleBarcodeReader
import com.google.zxing.multi.qrcode.QRCodeMultiReader

/** A barcode read: its text and its kind. */
data class Barcode(
    val text: String,
    val format: BarcodeFormat,
)

/** The kinds of barcode ZXing can both read and draw: what a card can be shown as. */
val DrawableFormats: Set<BarcodeFormat> =
    setOf(
        BarcodeFormat.AZTEC,
        BarcodeFormat.CODABAR,
        BarcodeFormat.CODE_39,
        BarcodeFormat.CODE_93,
        BarcodeFormat.CODE_128,
        BarcodeFormat.DATA_MATRIX,
        BarcodeFormat.EAN_8,
        BarcodeFormat.EAN_13,
        BarcodeFormat.ITF,
        BarcodeFormat.PDF_417,
        BarcodeFormat.QR_CODE,
        BarcodeFormat.UPC_A,
        BarcodeFormat.UPC_E,
    )

/** Reads barcodes with ZXing: from camera frames as they arrive, or from a picture. */
object BarcodeReader {
    /** Every barcode of [formats] in the picture at [uri] (a screenshot); empty if none, or it won't open. */
    fun fromImage(
        context: Context,
        uri: Uri,
        formats: Set<BarcodeFormat>,
    ): List<Barcode> {
        val bitmap =
            runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                    // Software, so its pixels can be read; big photos scaled down (codes survive it).
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val longest = maxOf(info.size.width, info.size.height)
                    if (longest > MAX_SIDE) decoder.setTargetSampleSize((longest + MAX_SIDE - 1) / MAX_SIDE)
                }
            }.getOrNull() ?: return emptyList()
        return fromBitmap(bitmap, formats)
    }

    fun fromBitmap(
        bitmap: Bitmap,
        formats: Set<BarcodeFormat>,
    ): List<Barcode> {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return readAll(RGBLuminanceSource(bitmap.width, bitmap.height, pixels), formats)
    }

    /** Every code in [source], trying hard (a still picture has time), light-on-dark codes too. */
    fun readAll(
        source: LuminanceSource,
        formats: Set<BarcodeFormat>,
    ): List<Barcode> {
        val hints = hints(formats) + (DecodeHintType.TRY_HARDER to true)

        fun all(s: LuminanceSource): List<Barcode> =
            try {
                val bitmap = BinaryBitmap(HybridBinarizer(s))
                // QR codes have a reader of their own for several in one picture; others go one by one.
                val results =
                    if (formats == setOf(BarcodeFormat.QR_CODE)) {
                        QRCodeMultiReader().decodeMultiple(bitmap, hints)
                    } else {
                        GenericMultipleBarcodeReader(MultiFormatReader()).decodeMultiple(bitmap, hints)
                    }
                results.map { Barcode(it.text, it.barcodeFormat) }.distinct()
            } catch (_: ReaderException) {
                emptyList()
            }
        return all(source).ifEmpty { all(source.invert()) }
    }

    private fun hints(formats: Set<BarcodeFormat>): Map<DecodeHintType, Any> =
        mapOf(
            DecodeHintType.POSSIBLE_FORMATS to formats.toList(),
            DecodeHintType.CHARACTER_SET to "UTF-8",
            // Codabar's start and stop letters kept, so the code draws again as it was printed.
            DecodeHintType.RETURN_CODABAR_START_END to true,
        )

    /**
     * Reads one camera frame's brightness plane. Frames come as the sensor sees them, usually
     * turned a quarter from the screen, so the frame is first turned upright: a barcode held level
     * on screen is then level for ZXing's line scanners. The frame as it came is tried next.
     */
    class FrameReader(
        formats: Set<BarcodeFormat>,
    ) {
        private val reader = MultiFormatReader().apply { setHints(hints(formats)) }

        fun read(
            luminance: ByteArray,
            width: Int,
            height: Int,
            rotationDegrees: Int,
        ): Barcode? {
            val upright =
                when (rotationDegrees) {
                    90, 270 -> {
                        PlanarYUVLuminanceSource(
                            rotate(luminance, width, height, rotationDegrees),
                            height,
                            width,
                            0,
                            0,
                            height,
                            width,
                            false,
                        )
                    }

                    else -> {
                        null
                    }
                }
            val asIs = PlanarYUVLuminanceSource(luminance, width, height, 0, 0, width, height, false)
            for (source in listOfNotNull(upright, asIs)) {
                (decode(source) ?: decode(source.invert()))?.let { return it }
            }
            return null
        }

        private fun decode(source: LuminanceSource): Barcode? =
            try {
                reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).let { Barcode(it.text, it.barcodeFormat) }
            } catch (_: ReaderException) {
                null
            } finally {
                reader.reset()
            }
    }

    /** CameraX's analyzer around [FrameReader]; [onCode] gets each code (on the analysis thread). */
    class Analyzer(
        formats: Set<BarcodeFormat>,
        private val onCode: (Barcode) -> Unit,
    ) : ImageAnalysis.Analyzer {
        private val frames = FrameReader(formats)
        private var buffer = ByteArray(0)

        override fun analyze(image: ImageProxy) {
            image.use {
                val plane = it.planes[0]
                val data = plane.buffer
                val width = it.width
                val height = it.height
                // Packed without row padding, so it can be turned.
                if (buffer.size != width * height) buffer = ByteArray(width * height)
                val stride = plane.rowStride
                if (stride == width) {
                    data.get(buffer, 0, minOf(buffer.size, data.remaining()))
                } else {
                    for (row in 0 until height) {
                        data.position(row * stride)
                        data.get(buffer, row * width, width)
                    }
                }
                frames.read(buffer, width, height, it.imageInfo.rotationDegrees)?.let(onCode)
            }
        }
    }

    /** [pixels] ([width] × [height], one byte each) turned clockwise by [degrees] (90 or 270). */
    internal fun rotate(
        pixels: ByteArray,
        width: Int,
        height: Int,
        degrees: Int,
    ): ByteArray {
        val out = ByteArray(pixels.size)
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                val i =
                    if (degrees == 90) {
                        x * height + (height - 1 - y)
                    } else {
                        (width - 1 - x) * height + y
                    }
                out[i] = pixels[row + x]
            }
        }
        return out
    }

    private const val MAX_SIDE = 2048
}
