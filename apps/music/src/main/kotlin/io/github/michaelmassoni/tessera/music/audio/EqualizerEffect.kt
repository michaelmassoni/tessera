package io.github.michaelmassoni.tessera.music.audio

import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import android.util.Log
import io.github.michaelmassoni.tessera.music.engine.Equalizer

/**
 * The equalizer on Music's own audio session (docs/music.md, Equalizer and ReplayGain): Android's
 * DynamicsProcessing with a ten-band pre-EQ, input gain lowered by the highest boost, and a
 * limiter so what's left can't clip.
 */
class EqualizerEffect {
    private var effect: DynamicsProcessing? = null
    private var session = 0
    private var on = false
    private var levels = Equalizer.Preset.Flat.levels!!

    /** Follows the player to a new audio session (ExoPlayer may change it). */
    fun attach(audioSession: Int) {
        if (audioSession == session && effect != null) return
        release()
        session = audioSession
        if (on) create()
    }

    fun set(
        on: Boolean,
        levels: List<Int>,
    ) {
        this.on = on
        this.levels = levels
        val effect = effect
        when {
            on && effect == null -> create()
            effect != null -> apply(effect)
        }
    }

    fun release() {
        effect?.release()
        effect = null
    }

    private fun create() {
        if (session == 0) return
        effect =
            try {
                val config =
                    DynamicsProcessing.Config
                        .Builder(
                            DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                            CHANNELS,
                            true,
                            Equalizer.BANDS_HZ.size,
                            false,
                            0,
                            false,
                            0,
                            true,
                        ).build()
                DynamicsProcessing(0, session, config).also(::apply)
            } catch (e: RuntimeException) {
                // No effect on this phone, or the session went away; the music plays on without it.
                Log.w(TAG, "No equalizer", e)
                null
            }
    }

    private fun apply(effect: DynamicsProcessing) {
        try {
            Equalizer.cutoffsHz().forEachIndexed { band, cutoff ->
                effect.setPreEqBandAllChannelsTo(band, DynamicsProcessing.EqBand(true, cutoff, levels[band].toFloat()))
            }
            effect.setInputGainAllChannelsTo(Equalizer.inputGainDb(levels))
            effect.setLimiterAllChannelsTo(
                DynamicsProcessing.Limiter(true, true, 0, LIMITER_ATTACK_MS, LIMITER_RELEASE_MS, LIMITER_RATIO, LIMITER_THRESHOLD_DB, 0f),
            )
            effect.enabled = on
        } catch (e: RuntimeException) {
            Log.w(TAG, "Equalizer not applied", e)
        }
    }

    companion object {
        private const val TAG = "EqualizerEffect"
        private const val CHANNELS = 2
        private const val LIMITER_ATTACK_MS = 1f
        private const val LIMITER_RELEASE_MS = 60f
        private const val LIMITER_RATIO = 10f
        private const val LIMITER_THRESHOLD_DB = -1f

        /** Whether this phone offers the effect at all (it's in AOSP, but a vendor could remove it). */
        val available: Boolean by lazy {
            AudioEffect.queryEffects().orEmpty().any { it.type == AudioEffect.EFFECT_TYPE_DYNAMICS_PROCESSING }
        }
    }
}
