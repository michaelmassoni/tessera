package io.github.michaelmassoni.tessera.recorder.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class ResamplerTest {
    private fun tone(
        hz: Double,
        rate: Int,
        seconds: Double,
    ) = FloatArray((rate * seconds).toInt()) { (0.5 * sin(2 * PI * hz * it / rate)).toFloat() }

    private fun resample(
        input: FloatArray,
        from: Int,
        chunk: Int = 4_096,
    ): FloatArray {
        val r = Resampler(from, 16_000)
        val out = mutableListOf<Float>()
        var i = 0
        while (i < input.size) {
            val n = minOf(chunk, input.size - i)
            out += r.process(input.copyOfRange(i, i + n)).toList()
            i += n
        }
        out += r.flush().toList()
        return out.toFloatArray()
    }

    private fun rms(
        x: FloatArray,
        from: Int,
        to: Int,
    ) = sqrt((from until to).sumOf { x[it].toDouble() * x[it] } / (to - from))

    @Test fun `the same rate passes through`() {
        val x = tone(440.0, 16_000, 0.1)
        assertArrayEquals(x, resample(x, 16_000), 0f)
    }

    @Test fun `the length follows the ratio`() {
        for (rate in listOf(44_100, 48_000, 8_000)) {
            val out = resample(FloatArray(rate * 2), rate)
            assertEquals("$rate", 32_000.0, out.size.toDouble(), 2.0)
        }
    }

    @Test fun `speech frequencies keep their level and shape`() {
        val out = resample(tone(1_000.0, 44_100, 1.0), 44_100)
        // Away from the edges, a 0.5 sine has an RMS of about 0.354.
        assertEquals(0.354, rms(out, 1_000, 15_000), 0.01)
        val expected = FloatArray(out.size) { (0.5 * sin(2 * PI * 1_000 * it / 16_000)).toFloat() }
        for (i in 1_000 until 15_000) assertEquals(expected[i], out[i], 0.02f)
    }

    @Test fun `what's above the new Nyquist frequency is filtered out, not folded back`() {
        val out = resample(tone(12_000.0, 48_000, 1.0), 48_000)
        assertTrue(rms(out, 1_000, 15_000) < 0.01)
    }

    @Test fun `the result doesn't depend on how the input is split`() {
        val x = tone(700.0, 48_000, 0.5)
        val whole = resample(x, 48_000, chunk = x.size)
        val bits = resample(x, 48_000, chunk = 333)
        assertEquals(whole.size, bits.size)
        for (i in whole.indices) assertTrue(abs(whole[i] - bits[i]) < 1e-5f)
    }
}
