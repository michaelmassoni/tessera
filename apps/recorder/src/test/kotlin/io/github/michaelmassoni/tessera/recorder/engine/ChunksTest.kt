package io.github.michaelmassoni.tessera.recorder.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class ChunksTest {
    @Test fun `cuts in the middle of the quietest frame before the full length`() {
        val samples = FloatArray(1_200) { 0.5f }
        // Quiet between 700 and 800: frame [700, 750) is the first silent one from the end... both are.
        for (i in 700 until 800) samples[i] = 0f
        // Piece 1000, look back 400, frames of 50: the later silent frame wins.
        assertEquals(775, Chunks.cut(samples, 1_200, piece = 1_000, window = 400, frame = 50))
    }

    @Test fun `with no pause it still cuts within the window`() {
        val samples = FloatArray(1_000) { if (it % 2 == 0) 0.5f else -0.5f }
        val cut = Chunks.cut(samples, 1_000, piece = 1_000, window = 400, frame = 50)
        assertEquals(975, cut)
    }

    @Test fun `a quieter stretch beats a louder one`() {
        val samples = FloatArray(1_000) { 0.5f }
        for (i in 650 until 700) samples[i] = 0.1f
        for (i in 900 until 950) samples[i] = 0.2f
        assertEquals(675, Chunks.cut(samples, 1_000, piece = 1_000, window = 400, frame = 50))
    }
}
