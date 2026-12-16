package io.github.michaelmassoni.tessera.music.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EqualizerTest {
    @Test
    fun `every preset but Custom sets all ten bands within range`() {
        Equalizer.Preset.entries.filter { it != Equalizer.Preset.Custom }.forEach { preset ->
            val levels = preset.levels!!
            assertEquals(preset.name, Equalizer.BANDS_HZ.size, levels.size)
            assertTrue(preset.name, levels.all { it in Equalizer.MIN_DB..Equalizer.MAX_DB })
        }
    }

    @Test
    fun `Custom plays the person's own levels`() {
        val custom = listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10)
        assertEquals(custom, Equalizer.levels(Equalizer.Preset.Custom, custom))
        assertEquals(Equalizer.Preset.Rock.levels, Equalizer.levels(Equalizer.Preset.Rock, custom))
    }

    @Test
    fun `moving a band starts from what was heard and stays in range`() {
        val rock = Equalizer.Preset.Rock.levels!!
        val moved = Equalizer.withBand(rock, band = 2, db = 40)
        assertEquals(Equalizer.MAX_DB, moved[2])
        assertEquals(rock.filterIndexed { i, _ -> i != 2 }, moved.filterIndexed { i, _ -> i != 2 })
    }

    @Test
    fun `band edges sit between centres and rise`() {
        val cutoffs = Equalizer.cutoffsHz()
        assertEquals(10, cutoffs.size)
        Equalizer.BANDS_HZ.forEachIndexed { i, hz -> assertTrue(cutoffs[i] > hz) }
        assertTrue(cutoffs.zipWithNext().all { (a, b) -> a < b })
        assertEquals(20_000f, cutoffs.last(), 0f)
        assertEquals(1414.2f, cutoffs[5], 0.1f)
    }

    @Test
    fun `the input is lowered by the highest boost only`() {
        assertEquals(-6f, Equalizer.inputGainDb(Equalizer.Preset.BassBoost.levels!!), 0f)
        assertEquals(0f, Equalizer.inputGainDb(Equalizer.Preset.BassReducer.levels!!), 0f)
    }

    @Test
    fun `custom levels survive settings and bad text gives flat`() {
        val levels = listOf(-12, 0, 3, 0, 0, 0, 0, 0, 0, 12)
        assertEquals(levels, Equalizer.parse(Equalizer.format(levels)))
        assertEquals(Equalizer.Preset.Flat.levels, Equalizer.parse(null))
        assertEquals(Equalizer.Preset.Flat.levels, Equalizer.parse("1,2,3"))
        assertEquals(Equalizer.Preset.Flat.levels, Equalizer.parse("a,b,c,d,e,f,g,h,i,j"))
    }
}
