package io.github.michaelmassoni.tessera.music.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import io.github.michaelmassoni.tessera.music.engine.Equalizer
import io.github.michaelmassoni.tessera.music.engine.ReplayGainMode
import io.github.michaelmassoni.tessera.music.engine.SortOrder

/** Music's own settings (kept in `settings.xml`, which Android backs up). */
class MusicSettings(
    context: Context,
) {
    private val prefs = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Look up lyrics on LRCLIB when the song has none of its own. Off until the person turns it on. */
    var onlineLyrics: Boolean
        get() = prefs.getBoolean("online_lyrics", false)
        set(value) = prefs.edit { putBoolean("online_lyrics", value) }

    /** How each library page is ordered and shown, remembered between visits. */
    fun sort(
        page: String,
        default: SortOrder,
    ): SortOrder = SortOrder.entries.firstOrNull { it.name == prefs.getString("sort_$page", null) } ?: default

    fun setSort(
        page: String,
        order: SortOrder,
    ) = prefs.edit { putString("sort_$page", order.name) }

    fun grid(
        page: String,
        default: Boolean,
    ): Boolean = prefs.getBoolean("grid_$page", default)

    fun setGrid(
        page: String,
        grid: Boolean,
    ) = prefs.edit { putBoolean("grid_$page", grid) }

    /** Artists by album artist (one per album's credit) rather than every track artist. */
    var albumArtists: Boolean
        get() = prefs.getBoolean("album_artists", true)
        set(value) = prefs.edit { putBoolean("album_artists", value) }

    /** Settings > Playback > ReplayGain. Off until chosen. */
    var replayGain: ReplayGainMode
        get() = ReplayGainMode.entries.firstOrNull { it.name == prefs.getString(REPLAY_GAIN, null) } ?: ReplayGainMode.Off
        set(value) = prefs.edit { putString(REPLAY_GAIN, value.name) }

    var equalizerOn: Boolean
        get() = prefs.getBoolean(EQ_ON, false)
        set(value) = prefs.edit { putBoolean(EQ_ON, value) }

    var equalizerPreset: Equalizer.Preset
        get() = Equalizer.Preset.entries.firstOrNull { it.name == prefs.getString(EQ_PRESET, null) } ?: Equalizer.Preset.Flat
        set(value) = prefs.edit { putString(EQ_PRESET, value.name) }

    /** The Custom preset's own levels, kept while another preset is tried. */
    var equalizerCustom: List<Int>
        get() = Equalizer.parse(prefs.getString(EQ_CUSTOM, null))
        set(value) = prefs.edit { putString(EQ_CUSTOM, Equalizer.format(value)) }

    /** What the equalizer's bands are set to. */
    val equalizerLevels: List<Int> get() = Equalizer.levels(equalizerPreset, equalizerCustom)

    /**
     * Calls [onChange] when ReplayGain or the equalizer changes. Keep the listener returned (it's
     * held weakly) and pass it to [stopListening].
     */
    fun onSoundChange(onChange: () -> Unit): SharedPreferences.OnSharedPreferenceChangeListener =
        SharedPreferences
            .OnSharedPreferenceChangeListener { _, key -> if (key in SOUND) onChange() }
            .also(prefs::registerOnSharedPreferenceChangeListener)

    fun stopListening(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.unregisterOnSharedPreferenceChangeListener(listener)

    private companion object {
        const val REPLAY_GAIN = "replay_gain"
        const val EQ_ON = "eq_on"
        const val EQ_PRESET = "eq_preset"
        const val EQ_CUSTOM = "eq_custom"
        val SOUND = setOf(REPLAY_GAIN, EQ_ON, EQ_PRESET, EQ_CUSTOM)
    }
}
