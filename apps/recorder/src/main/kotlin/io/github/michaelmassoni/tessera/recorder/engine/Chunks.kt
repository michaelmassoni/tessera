package io.github.michaelmassoni.tessera.recorder.engine

/**
 * Where to cut long audio into the pieces Whisper transcribes one at a time (docs/recorder.md,
 * "How"): at the quietest moment shortly before the piece's full length, so a word is rarely cut
 * in half.
 */
object Chunks {
    /** Whisper's sample rate. */
    const val RATE = 16_000

    /** A piece's full length: five minutes, about 20 MB of samples. */
    const val PIECE = 5 * 60 * RATE

    /** How far back from [PIECE] to look for a pause. */
    const val WINDOW = 20 * RATE

    /** Loudness is compared over 50 ms frames. */
    const val FRAME = RATE / 20

    /** A tail shorter than this (a quarter of a second) isn't worth transcribing. */
    const val MIN_PIECE = RATE / 4

    /**
     * The end of the first piece in [samples] (the first [length] are valid, at least [piece]
     * long): the middle of the quietest [frame] in the [window] before [piece].
     */
    fun cut(
        samples: FloatArray,
        length: Int,
        piece: Int = PIECE,
        window: Int = WINDOW,
        frame: Int = FRAME,
    ): Int {
        require(length >= piece)
        val from = (piece - window).coerceAtLeast(0)
        var best = piece
        var bestEnergy = Double.MAX_VALUE
        var start = piece - frame
        // From the end backwards: on a tie, the later pause wins (a longer piece).
        while (start >= from) {
            var energy = 0.0
            for (i in start until start + frame) energy += samples[i] * samples[i]
            if (energy < bestEnergy) {
                bestEnergy = energy
                best = start + frame / 2
            }
            start -= frame
        }
        return best
    }
}
