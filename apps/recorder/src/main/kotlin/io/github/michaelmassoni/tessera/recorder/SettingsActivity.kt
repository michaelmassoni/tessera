package io.github.michaelmassoni.tessera.recorder

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.michaelmassoni.tessera.core.settings.ChoiceSetting
import io.github.michaelmassoni.tessera.core.settings.InfoSetting
import io.github.michaelmassoni.tessera.core.settings.LauncherIcon
import io.github.michaelmassoni.tessera.core.settings.SettingsCategory
import io.github.michaelmassoni.tessera.core.settings.SettingsGroup
import io.github.michaelmassoni.tessera.core.settings.SettingsNote
import io.github.michaelmassoni.tessera.core.settings.SettingsTile
import io.github.michaelmassoni.tessera.core.settings.SwitchSetting
import io.github.michaelmassoni.tessera.core.settings.TesseraSettingsActivity
import io.github.michaelmassoni.tessera.recorder.data.Quality
import io.github.michaelmassoni.tessera.recorder.data.SpeechModel
import io.github.michaelmassoni.tessera.recorder.data.Transcription
import io.github.michaelmassoni.tessera.recorder.data.Whisper
import io.github.michaelmassoni.tessera.recorder.service.SpeechService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.github.michaelmassoni.tessera.core.design.R as DesignR

class SettingsActivity : TesseraSettingsActivity() {
    override val launcherIcon =
        LauncherIcon.of(
            glyph = R.drawable.ic_launcher_foreground,
            colourBackground = R.color.ic_launcher_background,
            lightBackground = R.color.ic_launcher_light_background,
            lightForeground = R.color.ic_launcher_light_foreground,
            darkBackground = R.color.ic_launcher_dark_background,
            darkForeground = R.color.ic_launcher_dark_foreground,
        )

    @Composable
    override fun categories(): List<SettingsCategory> {
        var quality by remember { mutableStateOf(Quality.get(this)) }
        return listOf(
            SettingsCategory(
                key = "recording",
                title = stringResource(R.string.settings_recording),
                icon = DesignR.drawable.ic_mic,
                summary =
                    stringResource(
                        if (quality ==
                            Quality.Standard
                        ) {
                            R.string.settings_quality_standard_summary
                        } else {
                            R.string.settings_quality_high_summary
                        },
                    ),
            ) {
                SettingsGroup {
                    ChoiceSetting(
                        title = stringResource(R.string.settings_quality),
                        options = Quality.entries,
                        selected = quality,
                        label = { stringResource(if (it == Quality.Standard) R.string.quality_standard else R.string.quality_high) },
                        onSelect = { q ->
                            quality = q
                            Quality.set(this@SettingsActivity, q)
                        },
                    )
                }
            },
            transcription(),
        )
    }

    /** Settings > Transcription (docs/recorder.md, "Turning it on"). */
    @Composable
    private fun transcription(): SettingsCategory {
        val status by SpeechService.status.collectAsStateWithLifecycle()
        val available by produceState(true) { value = withContext(Dispatchers.IO) { Whisper.available } }
        var enabled by remember { mutableStateOf(Transcription.enabled(this)) }
        // Until the file has been looked at: on means installed, except after a restore on another phone.
        var installed by remember { mutableStateOf(enabled) }
        var asking by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        // Again when a download ends: it may have failed, and turned transcription back off.
        LaunchedEffect(status.downloading == null, status.downloadFailed) {
            installed = withContext(Dispatchers.IO) { SpeechModel(this@SettingsActivity).installed }
            enabled = Transcription.enabled(this@SettingsActivity)
        }

        fun setEnabled(on: Boolean) {
            enabled = on
            Transcription.setEnabled(this, on)
        }
        return SettingsCategory(
            key = TRANSCRIPTION,
            title = stringResource(R.string.settings_transcription),
            icon = DesignR.drawable.ic_lyrics,
            summary =
                stringResource(
                    if (enabled && installed) R.string.settings_transcription_on else R.string.settings_transcription_off,
                ),
        ) {
            if (!available) {
                SettingsGroup {
                    InfoSetting(
                        title = stringResource(R.string.settings_transcription),
                        summary = stringResource(R.string.transcription_unavailable),
                    )
                }
                return@SettingsCategory
            }
            val downloading = status.downloading
            SettingsGroup {
                SwitchSetting(
                    title = stringResource(R.string.transcribe_setting),
                    // A restored backup can have it on without the model: off, so turning it on offers the download.
                    checked = enabled && (installed || downloading != null),
                    summary =
                        when {
                            downloading != null -> stringResource(R.string.downloading_model, downloading)
                            status.downloadFailed -> stringResource(R.string.download_failed)
                            else -> stringResource(R.string.transcribe_setting_summary)
                        },
                    onCheckedChange = { on ->
                        when {
                            !on -> {
                                setEnabled(false)
                                if (downloading != null) SpeechService.cancelDownload(this@SettingsActivity)
                            }

                            installed -> {
                                setEnabled(true)
                            }

                            else -> {
                                asking = true
                            }
                        }
                    },
                )
                if (downloading != null) {
                    SettingsTile {
                        LinearProgressIndicator(progress = { downloading / 100f }, modifier = Modifier.fillMaxWidth().padding(16.dp))
                    }
                }
                if (installed) {
                    InfoSetting(
                        title = stringResource(R.string.remove_model),
                        summary = stringResource(R.string.remove_model_summary, SpeechModel.SIZE_MB),
                        external = false,
                        onClick = {
                            setEnabled(false)
                            installed = false
                            SpeechService.clear(this@SettingsActivity)
                            scope.launch(Dispatchers.IO) { SpeechModel(this@SettingsActivity).remove() }
                        },
                    )
                }
            }
            SettingsNote(stringResource(R.string.transcription_english))
            if (asking) {
                AlertDialog(
                    onDismissRequest = { asking = false },
                    title = { Text(stringResource(R.string.download_model_title)) },
                    text = { Text(stringResource(R.string.download_model_text, SpeechModel.SIZE_MB)) },
                    confirmButton = {
                        TextButton(onClick = {
                            asking = false
                            setEnabled(true)
                            SpeechService.download(this@SettingsActivity)
                        }) { Text(stringResource(R.string.download)) }
                    },
                    dismissButton = { TextButton(onClick = { asking = false }) { Text(stringResource(R.string.cancel)) } },
                )
            }
        }
    }

    companion object {
        /** The Transcription page's key, to open it from the player. */
        const val TRANSCRIPTION = "transcription"
    }
}
