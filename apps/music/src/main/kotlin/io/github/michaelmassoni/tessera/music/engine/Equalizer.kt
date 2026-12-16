package io.github.michaelmassoni.tessera.music.engine

import kotlin.math.sqrt

/**
 * Settings > Equalizer (docs/music.md, Equalizer and ReplayGain): ten bands, the same on every
 * phone, each [MIN_DB] to [MAX_DB] in whole dB.
 */
object Equalizer {
    /** Each band's centre, in Hz. */
    val BANDS_HZ = listOf(31, 62, 125, 250, 500, 1_000, 2_000, 4_000, 8_000, 16_000)
    const val MIN_DB = -12
    const val MAX_DB = 12

    /** The top of the last band: the top of hearing. */
    private const val TOP_HZ = 20_000f

    enum class Preset(
        /** Level per band in dB; null for [Custom], which keeps the person's own. */
        val levels: List<Int>?,
    ) {
        Flat(listOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0)),
        BassBoost(listOf(6, 5, 4, 2, 0, 0, 0, 0, 0, 0)),
        BassReducer(listOf(-6, -5, -4, -2, 0, 0, 0, 0, 0, 0)),
        TrebleBoost(listOf(0, 0, 0, 0, 0, 1, 2, 4, 5, 6)),
        TrebleReducer(listOf(0, 0, 0, 0, 0, -1, -2, -4, -5, -6)),
        Vocal(listOf(-2, -2, -1, 1, 3, 4, 4, 3, 1, 0)),
        Rock(listOf(5, 4, 3, 1, -1, -1, 1, 3, 4, 5)),
        Pop(listOf(-1, 0, 2, 4, 4, 3, 1, 0, -1, -1)),
        Jazz(listOf(3, 2, 1, 2, -1, -1, 0, 1, 2, 3)),
        Classical(listOf(0, 0, 0, 0, 0, 0, -2, -3, -3, -4)),
        Dance(listOf(6, 5, 3, 0, 0, -2, -2, 0, 2, 3)),
        HipHop(listOf(5, 4, 2, 3, -1, -1, 1, -1, 2, 3)),
        Acoustic(listOf(4, 4, 3, 1, 2, 2, 3, 3, 3, 2)),
        Custom(null),
    }

    /** What the bands are set to: the preset's levels, or the custom ones for [Preset.Custom]. */
    fun levels(
        preset: Preset,
        custom: List<Int>,
    ): List<Int> = preset.levels ?: custom

    /** The custom levels after moving [band] to [db] (clamped), starting from what was heard. */
    fun withBand(
        current: List<Int>,
        band: Int,
        db: Int,
    ): List<Int> = current.mapIndexed { i, level -> if (i == band) db.coerceIn(MIN_DB, MAX_DB) else level }

    /**
     * Where each band ends, in Hz: halfway (on a log scale) to the next band's centre, the last at
     * the top of hearing. Android's DynamicsProcessing describes bands by their upper edge.
     */
    fun cutoffsHz(): List<Float> =
        BANDS_HZ.mapIndexed { i, hz ->
            BANDS_HZ.getOrNull(i + 1)?.let { next -> sqrt(hz.toFloat() * next) } ?: TOP_HZ
        }

    /** Lowered by the highest boost, so a curve shapes the sound rather than only making it louder. */
    fun inputGainDb(levels: List<Int>): Float = -(levels.maxOrNull() ?: 0).coerceAtLeast(0).toFloat()

    /** Custom levels as kept in settings: "3,2,0,…". Anything unreadable gives a flat curve. */
    fun parse(text: String?): List<Int> {
        val levels = text?.split(',')?.map { it.trim().toIntOrNull() }
        return if (levels == null || levels.size != BANDS_HZ.size || levels.any { it == null }) {
            Preset.Flat.levels!!
        } else {
            levels.map { it!!.coerceIn(MIN_DB, MAX_DB) }
        }
    }

    fun format(levels: List<Int>): String = levels.joinToString(",")
}
