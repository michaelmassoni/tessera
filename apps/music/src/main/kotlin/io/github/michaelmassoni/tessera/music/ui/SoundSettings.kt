package io.github.michaelmassoni.tessera.music.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.core.design.TesseraTheme
import io.github.michaelmassoni.tessera.core.settings.ChoiceSetting
import io.github.michaelmassoni.tessera.core.settings.RadioSetting
import io.github.michaelmassoni.tessera.core.settings.RadioSettings
import io.github.michaelmassoni.tessera.core.settings.SettingsGroup
import io.github.michaelmassoni.tessera.core.settings.SettingsHeader
import io.github.michaelmassoni.tessera.core.settings.SettingsNote
import io.github.michaelmassoni.tessera.core.settings.SettingsTile
import io.github.michaelmassoni.tessera.core.settings.SwitchSetting
import io.github.michaelmassoni.tessera.music.R
import io.github.michaelmassoni.tessera.music.engine.Equalizer
import io.github.michaelmassoni.tessera.music.engine.ReplayGainMode
import kotlin.math.roundToInt

/** Settings > Playback: ReplayGain (docs/music.md, Equalizer and ReplayGain). */
@Composable
fun PlaybackSettings(
    mode: ReplayGainMode,
    onMode: (ReplayGainMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        SettingsHeader(stringResource(R.string.replay_gain))
        SettingsGroup {
            RadioSettings {
                ReplayGainMode.entries.forEach { m ->
                    RadioSetting(title = m.label(), selected = m == mode, onSelect = { onMode(m) }, summary = m.summary())
                }
            }
        }
        SettingsNote(stringResource(R.string.replay_gain_about))
    }
}

/** Settings > Equalizer: on or off, a preset, and the ten bands. */
@Composable
fun EqualizerSettings(
    available: Boolean,
    on: Boolean,
    preset: Equalizer.Preset,
    levels: List<Int>,
    onOn: (Boolean) -> Unit,
    onPreset: (Equalizer.Preset) -> Unit,
    onBand: (band: Int, db: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        if (!available) {
            Text(
                stringResource(R.string.equalizer_unavailable),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
            return@Column
        }
        SettingsGroup {
            SwitchSetting(
                title = stringResource(R.string.equalizer),
                checked = on,
                onCheckedChange = onOn,
                summary = stringResource(R.string.equalizer_summary),
            )
            ChoiceSetting(
                title = stringResource(R.string.equalizer_preset),
                options = Equalizer.Preset.entries,
                selected = preset,
                label = { it.label() },
                onSelect = onPreset,
            )
        }
        SettingsGroup(Modifier.padding(top = 16.dp)) {
            SettingsTile {
                Column(Modifier.padding(vertical = 8.dp)) {
                    Equalizer.BANDS_HZ.forEachIndexed { band, hz ->
                        BandSlider(hz = hz, db = levels[band], enabled = on, onChange = { onBand(band, it) })
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BandSlider(
    hz: Int,
    db: Int,
    enabled: Boolean,
    onChange: (Int) -> Unit,
) {
    val name = if (hz >= 1_000) stringResource(R.string.equalizer_khz, hz / 1_000) else stringResource(R.string.equalizer_hz, hz)
    val level = stringResource(R.string.equalizer_db, db)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 16.dp)) {
        // The slider says both, so the captions are hidden from TalkBack.
        Text(
            name,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.width(56.dp).clearAndSetSemantics {},
        )
        val state =
            remember {
                SliderState(
                    db.toFloat(),
                    steps = Equalizer.MAX_DB - Equalizer.MIN_DB - 1,
                    trackRange = Equalizer.MIN_DB.toFloat()..Equalizer.MAX_DB.toFloat(),
                )
            }
        state.value = db.toFloat()
        Slider(
            state = state,
            onValueChange = { value -> value.roundToInt().takeIf { it != db }?.let(onChange) },
            enabled = enabled,
            modifier =
                Modifier.weight(1f).semantics {
                    contentDescription = name
                    stateDescription = level
                },
        )
        Text(
            level,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.End,
            modifier = Modifier.width(56.dp).clearAndSetSemantics {},
        )
    }
}

@Composable
private fun ReplayGainMode.label(): String =
    stringResource(
        when (this) {
            ReplayGainMode.Off -> R.string.replay_gain_off
            ReplayGainMode.Track -> R.string.replay_gain_track
            ReplayGainMode.Album -> R.string.replay_gain_album
        },
    )

@Composable
private fun ReplayGainMode.summary(): String =
    stringResource(
        when (this) {
            ReplayGainMode.Off -> R.string.replay_gain_off_summary
            ReplayGainMode.Track -> R.string.replay_gain_track_summary
            ReplayGainMode.Album -> R.string.replay_gain_album_summary
        },
    )

/** "ReplayGain: Track", for the settings list. */
@Composable
fun replayGainSummary(mode: ReplayGainMode): String = stringResource(R.string.replay_gain_summary, mode.label())

@Composable
fun Equalizer.Preset.label(): String =
    stringResource(
        when (this) {
            Equalizer.Preset.Flat -> R.string.preset_flat
            Equalizer.Preset.BassBoost -> R.string.preset_bass_boost
            Equalizer.Preset.BassReducer -> R.string.preset_bass_reducer
            Equalizer.Preset.TrebleBoost -> R.string.preset_treble_boost
            Equalizer.Preset.TrebleReducer -> R.string.preset_treble_reducer
            Equalizer.Preset.Vocal -> R.string.preset_vocal
            Equalizer.Preset.Rock -> R.string.preset_rock
            Equalizer.Preset.Pop -> R.string.preset_pop
            Equalizer.Preset.Jazz -> R.string.preset_jazz
            Equalizer.Preset.Classical -> R.string.preset_classical
            Equalizer.Preset.Dance -> R.string.preset_dance
            Equalizer.Preset.HipHop -> R.string.preset_hip_hop
            Equalizer.Preset.Acoustic -> R.string.preset_acoustic
            Equalizer.Preset.Custom -> R.string.preset_custom
        },
    )

@Preview(showBackground = true)
@Composable
private fun PlaybackSettingsPreview() {
    TesseraTheme(dynamicColor = false) {
        Surface { PlaybackSettings(mode = ReplayGainMode.Album, onMode = {}) }
    }
}

@Preview(showBackground = true, heightDp = 900)
@Composable
private fun EqualizerSettingsPreview() {
    TesseraTheme(dynamicColor = false) {
        Surface {
            EqualizerSettings(
                available = true,
                on = true,
                preset = Equalizer.Preset.Rock,
                levels = Equalizer.Preset.Rock.levels!!,
                onOn = {},
                onPreset = {},
                onBand = { _, _ -> },
            )
        }
    }
}
