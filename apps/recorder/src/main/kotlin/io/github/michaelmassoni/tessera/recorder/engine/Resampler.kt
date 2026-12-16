package io.github.michaelmassoni.tessera.recorder.engine

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin

/**
 * Brings mono audio from [inRate] to [outRate] (Whisper's 16 kHz), a buffer at a time. A
 * windowed-sinc filter keeps what's above the new Nyquist frequency from folding back in as noise.
 * The kernel is tabulated, so each output sample costs a few dozen multiplications.
 */
class Resampler(
    private val inRate: Int,
    private val outRate: Int,
) {
    private val step = inRate.toDouble() / outRate

    /** The filter's cutoff as a fraction of the input rate: just under the output's Nyquist. */
    private val cutoff = 0.5 * min(1.0, outRate.toDouble() / inRate) * ROLLOFF

    /** Input samples either side of an output sample that the kernel reaches. */
    private val halfWidth = ZERO_CROSSINGS / (2 * cutoff)
    private val table = FloatArray((ceil(halfWidth).toInt() + 2) * RESOLUTION)

    /** Input not yet used up; [position] is where the next output sample falls in it. */
    private var pending = FloatArray(4096)
    private var pendingSize = 0
    private var position = 0.0

    init {
        for (i in table.indices) {
            val d = i.toDouble() / RESOLUTION
            table[i] = if (d > halfWidth) 0f else kernel(d).toFloat()
        }
    }

    /** Resamples [count] samples of [input]; returns what's ready (the rest waits for more input or [flush]). */
    fun process(
        input: FloatArray,
        count: Int = input.size,
    ): FloatArray {
        if (inRate == outRate) return input.copyOf(count)
        append(input, count)
        return drain(pendingSize - halfWidth)
    }

    /** The output still held back, treating what follows the input as silence. */
    fun flush(): FloatArray {
        if (inRate == outRate) return FloatArray(0)
        val out = drain(pendingSize.toDouble())
        pendingSize = 0
        position = 0.0
        return out
    }

    private fun append(
        input: FloatArray,
        count: Int,
    ) {
        if (pendingSize + count > pending.size) pending = pending.copyOf(maxOf(pending.size * 2, pendingSize + count))
        input.copyInto(pending, pendingSize, 0, count)
        pendingSize += count
    }

    /** Output samples while [position] is below [limit]; then drops the input no longer needed. */
    private fun drain(limit: Double): FloatArray {
        val count = if (limit <= position) 0 else ceil((limit - position) / step).toInt()
        val out = FloatArray(count)
        val gain = (2 * cutoff).toFloat()
        for (n in 0 until count) {
            val t = position + n * step
            val first = ceil(t - halfWidth).toInt().coerceAtLeast(0)
            val last = floor(t + halfWidth).toInt().coerceAtMost(pendingSize - 1)
            var sum = 0f
            for (k in first..last) {
                val d = abs(t - k) * RESOLUTION
                sum += pending[k] * table[d.toInt()]
            }
            out[n] = sum * gain
        }
        position += count * step
        // Keep the input the next output sample's kernel still reaches.
        val keepFrom = (floor(position - halfWidth).toInt()).coerceIn(0, pendingSize)
        if (keepFrom > 0) {
            pending.copyInto(pending, 0, keepFrom, pendingSize)
            pendingSize -= keepFrom
            position -= keepFrom
        }
        return out
    }

    /** sinc(2·cutoff·d) under a Blackman window reaching zero at [halfWidth]. */
    private fun kernel(d: Double): Double {
        val x = 2 * cutoff * d
        val sinc = if (x == 0.0) 1.0 else sin(PI * x) / (PI * x)
        val w = d / halfWidth
        val window = 0.42 + 0.5 * cos(PI * w) + 0.08 * cos(2 * PI * w)
        return sinc * window
    }

    private companion object {
        const val ZERO_CROSSINGS = 8
        const val ROLLOFF = 0.9
        const val RESOLUTION = 128
    }
}
