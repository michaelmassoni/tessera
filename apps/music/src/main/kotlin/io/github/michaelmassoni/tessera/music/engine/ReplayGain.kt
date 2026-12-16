package io.github.michaelmassoni.tessera.music.engine

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow

/** Settings > Playback > ReplayGain (docs/music.md, Equalizer and ReplayGain). */
enum class ReplayGainMode { Off, Track, Album }

/**
 * A song's ReplayGain values: gains in dB against ReplayGain's −18 LUFS reference, peaks as linear
 * sample values (1.0 is full scale). Null when the song doesn't say.
 */
@Serializable
data class ReplayGainInfo(
    val trackGain: Float? = null,
    val albumGain: Float? = null,
    val trackPeak: Float? = null,
    val albumPeak: Float? = null,
) {
    val isEmpty: Boolean get() = trackGain == null && albumGain == null

    /** These values, with what's missing taken from [other]. */
    fun orElse(other: ReplayGainInfo?): ReplayGainInfo =
        if (other == null) {
            this
        } else {
            ReplayGainInfo(
                trackGain = trackGain ?: other.trackGain,
                albumGain = albumGain ?: other.albumGain,
                trackPeak = trackPeak ?: other.trackPeak,
                albumPeak = albumPeak ?: other.albumPeak,
            )
        }

    companion object {
        val NONE = ReplayGainInfo()

        /** Values made safe: gains beyond ±[ReplayGain.MAX_GAIN_DB] and peaks that aren't positive are dropped. */
        fun of(
            trackGain: Float?,
            albumGain: Float?,
            trackPeak: Float?,
            albumPeak: Float?,
        ) = ReplayGainInfo(gain(trackGain), gain(albumGain), peak(trackPeak), peak(albumPeak))

        private fun gain(value: Float?) = value?.takeIf { it.isFinite() && abs(it) <= ReplayGain.MAX_GAIN_DB }

        private fun peak(value: Float?) = value?.takeIf { it.isFinite() && it > 0f }
    }
}

object ReplayGain {
    /** Gains beyond this are taken to be a broken tag. */
    internal const val MAX_GAIN_DB = 60f

    /** Opus's R128 gains are against −23 LUFS; ReplayGain's reference is 5 dB louder. */
    private const val R128_TO_REPLAYGAIN_DB = 5f

    /**
     * Reads ReplayGain from a file's tags, as (name, value) pairs in any case: Vorbis comments,
     * ID3 `TXXX` descriptions and iTunes `----` names all use the same names. Opus's
     * `R128_*_GAIN` (Q7.8 fixed point) counts when there's no `REPLAYGAIN_*_GAIN`.
     */
    fun fromTags(tags: List<Pair<String, String>>): ReplayGainInfo {
        val byName = tags.associate { (name, value) -> name.trim().uppercase() to value }

        fun gain(kind: String) =
            byName["REPLAYGAIN_${kind}_GAIN"]?.let(::parseGain)
                ?: byName["R128_${kind}_GAIN"]?.let(::parseR128)

        return ReplayGainInfo.of(
            trackGain = gain("TRACK"),
            albumGain = gain("ALBUM"),
            trackPeak = byName["REPLAYGAIN_TRACK_PEAK"]?.let(::parsePeak),
            albumPeak = byName["REPLAYGAIN_ALBUM_PEAK"]?.let(::parsePeak),
        )
    }

    /** "-6.54 dB", "+1.2dB", "-6,54 dB" (a comma for the decimal point is seen in the wild). */
    fun parseGain(text: String): Float? =
        text
            .trim()
            .removeSuffix("dB")
            .removeSuffix("db")
            .removeSuffix("DB")
            .trim()
            .removePrefix("+")
            .replace(',', '.')
            .toFloatOrNull()

    fun parsePeak(text: String): Float? = text.trim().replace(',', '.').toFloatOrNull()

    /** An R128 gain: a whole number of 1/256 dB, against −23 LUFS. */
    fun parseR128(text: String): Float? = text.trim().toIntOrNull()?.let { it / 256f + R128_TO_REPLAYGAIN_DB }

    /**
     * What to multiply the song's samples by: 1 when off or untagged. Album falls back to the
     * track gain. Never so much that the song's peak would clip.
     */
    fun factor(
        info: ReplayGainInfo,
        mode: ReplayGainMode,
    ): Float {
        val (gain, peak) =
            when (mode) {
                ReplayGainMode.Off -> {
                    return 1f
                }

                ReplayGainMode.Track -> {
                    (info.trackGain ?: info.albumGain) to (info.trackPeak ?: info.albumPeak)
                }

                ReplayGainMode.Album -> {
                    if (info.albumGain != null) {
                        info.albumGain to (info.albumPeak ?: info.trackPeak)
                    } else {
                        info.trackGain to (info.trackPeak ?: info.albumPeak)
                    }
                }
            }
        if (gain == null) return 1f
        val factor = 10f.pow(gain / 20f)
        return if (peak != null && factor * peak > 1f) min(factor, 1f / peak) else factor
    }
}
