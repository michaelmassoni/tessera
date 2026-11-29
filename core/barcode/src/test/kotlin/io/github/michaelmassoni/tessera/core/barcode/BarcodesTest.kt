package io.github.michaelmassoni.tessera.core.barcode

import com.google.zxing.BarcodeFormat
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.BitMatrix
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BarcodesTest {
    private val samples =
        mapOf(
            BarcodeFormat.QR_CODE to "https://example.org/card/12345",
            BarcodeFormat.AZTEC to "M1DOE/JANE EABC123 MELSYDQF 0401",
            BarcodeFormat.DATA_MATRIX to "9300000123456",
            BarcodeFormat.PDF_417 to "PASS-0001-ABCD",
            BarcodeFormat.CODE_128 to "6280001234567890",
            BarcodeFormat.CODE_39 to "CARD-42",
            BarcodeFormat.CODE_93 to "CARD93",
            BarcodeFormat.CODABAR to "A40156B",
            BarcodeFormat.EAN_13 to "9310000123458",
            BarcodeFormat.EAN_8 to "96385074",
            BarcodeFormat.UPC_A to "036000291452",
            BarcodeFormat.UPC_E to "01234565",
            BarcodeFormat.ITF to "00012345600012",
        )

    @Test fun `every drawable format draws and reads back`() {
        assertEquals(DrawableFormats, samples.keys)
        for ((format, text) in samples) {
            val matrix = Barcodes.encode(text, format) ?: error("$format didn't draw")
            val (pixels, w, h) = render(matrix)
            val read = BarcodeReader.readAll(RGBLuminanceSource(w, h, pixels), DrawableFormats)
            assertEquals("$format", listOf(Barcode(text, format)), read)
        }
    }

    @Test fun `light codes on dark ground read too`() {
        val matrix = Barcodes.encode("inverted", BarcodeFormat.QR_CODE)!!
        val (pixels, w, h) = render(matrix, invert = true)
        assertEquals(listOf("inverted"), BarcodeReader.readAll(RGBLuminanceSource(w, h, pixels), DrawableFormats).map { it.text })
    }

    @Test fun `what a format can't hold doesn't draw`() {
        assertNull(Barcodes.encode("not digits", BarcodeFormat.EAN_13))
        assertNull(Barcodes.encode("12", BarcodeFormat.EAN_13))
        assertNull(Barcodes.encode("x".repeat(5000), BarcodeFormat.QR_CODE))
    }

    @Test fun `frames are turned upright`() {
        val pixels = byteArrayOf(1, 2, 3, 4, 5, 6) // 3 wide, 2 high
        assertArrayEquals(byteArrayOf(4, 1, 5, 2, 6, 3), BarcodeReader.rotate(pixels, 3, 2, 90))
        assertArrayEquals(byteArrayOf(3, 6, 2, 5, 1, 4), BarcodeReader.rotate(pixels, 3, 2, 270))
    }

    @Test fun `a bar code across a sideways camera frame reads`() {
        val matrix = Barcodes.encode("9310000123458", BarcodeFormat.EAN_13)!!
        val (argb, w, h) = render(matrix)
        val gray = ByteArray(argb.size) { (argb[it] and 0xff).toByte() }
        // The sensor sees the level bar code turned a quarter: as it would arrive with rotation 90.
        val sideways = BarcodeReader.rotate(gray, w, h, 270)
        val read = BarcodeReader.FrameReader(DrawableFormats).read(sideways, h, w, 90)
        assertEquals(Barcode("9310000123458", BarcodeFormat.EAN_13), read)
    }

    /** [matrix] as ARGB pixels, 4 per module, a quiet zone round it; bar codes 80 pixels tall. */
    private fun render(
        matrix: BitMatrix,
        invert: Boolean = false,
    ): Triple<IntArray, Int, Int> {
        val scale = 4
        val margin = 12 * scale
        val rowScale = if (Barcodes.isLinear(matrix)) 80 else scale
        val w = matrix.width * scale + 2 * margin
        val h = matrix.height * rowScale + 2 * margin
        val dark = if (invert) -1 else 0xff000000.toInt()
        val light = if (invert) 0xff000000.toInt() else -1
        val pixels = IntArray(w * h) { light }
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                if (!matrix[x, y]) continue
                for (dy in 0 until rowScale) {
                    for (dx in 0 until scale) pixels[(margin + y * rowScale + dy) * w + margin + x * scale + dx] = dark
                }
            }
        }
        return Triple(pixels, w, h)
    }
}
