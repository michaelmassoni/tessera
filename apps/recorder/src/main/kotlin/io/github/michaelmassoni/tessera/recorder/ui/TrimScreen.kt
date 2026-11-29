package io.github.michaelmassoni.tessera.recorder.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.RangeSliderState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.recorder.R
import io.github.michaelmassoni.tessera.recorder.data.Recording
import io.github.michaelmassoni.tessera.recorder.engine.Durations
import io.github.michaelmassoni.tessera.recorder.engine.Trim
import io.github.michaelmassoni.tessera.recorder.engine.Waveform
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/**
 * Trimming a recording: drag the two ends of the range under the waveform to the part to keep,
 * play it, then save it as a new recording or replace the original (after asking).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TrimScreen(
    recording: Recording,
    waveform: Waveform?,
    playback: Playback,
    controls: PlaybackControls,
    busy: Boolean,
    onTrim: (startMs: Long, endMs: Long, asCopy: Boolean) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    snackbar: SnackbarHostState = SnackbarHostState(),
) {
    BackHandler(onBack = onClose)
    val duration = playback.durationMs.takeIf { it > 0 } ?: recording.durationMs
    var start by rememberSaveable { mutableLongStateOf(0L) }
    var end by rememberSaveable { mutableLongStateOf(duration) }
    var replacing by rememberSaveable { mutableStateOf(false) }
    // Playing the selection stops at its end.
    LaunchedEffect(playback.playing && playback.positionMs >= end) {
        if (playback.playing && playback.positionMs >= end) controls.toggle()
    }
    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.trim)) },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(painterResource(DesignR.drawable.ic_close), contentDescription = stringResource(R.string.close_trim))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 24.dp),
        ) {
            Text(recording.title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(vertical = 8.dp))
            Spacer(Modifier.weight(1f))
            val span = duration.coerceAtLeast(1).toFloat()
            TrimWaveform(
                waveform,
                start / span,
                end / span,
                playback.positionMs / span,
                description = stringResource(R.string.trim_waveform_description, Durations.clock(start), Durations.clock(end)),
                modifier = Modifier.fillMaxWidth().widthIn(max = 720.dp).height(140.dp),
            )
            val rangeLabel = stringResource(R.string.trim_range)
            val slider = remember(span) { RangeSliderState(0f, span, 0, 0f..span) }
            slider.startValue = start.toFloat()
            slider.endValue = end.toFloat()
            RangeSlider(
                state = slider,
                onValueChange = { r ->
                    val (s, e) = Trim.clamp(r.start.toLong(), r.endInclusive.toLong(), duration)
                    start = s
                    end = e
                },
                enabled = !busy,
                // Near the screen's edges: keep Android's back swipe from taking the handles.
                modifier =
                    Modifier.fillMaxWidth().widthIn(max = 720.dp).systemGestureExclusion().semantics {
                        contentDescription =
                            rangeLabel
                    },
            )
            Row(Modifier.fillMaxWidth().widthIn(max = 720.dp)) {
                Text(Durations.clock(start), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                Text(
                    stringResource(R.string.trim_selected, Durations.clock(end - start)),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    Durations.clock(end),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.End,
                )
            }
            Spacer(Modifier.weight(1f))
            FilledIconButton(
                onClick = {
                    if (!playback.playing && playback.positionMs !in start until end) controls.seekTo(start)
                    controls.toggle()
                },
                modifier = Modifier.size(72.dp),
            ) {
                Icon(
                    painterResource(if (playback.playing) DesignR.drawable.ic_pause_filled else DesignR.drawable.ic_play_arrow_filled),
                    contentDescription = stringResource(if (playback.playing) R.string.pause else R.string.play),
                    modifier = Modifier.size(36.dp),
                )
            }
            val changes = Trim.changes(start, end, duration) && !busy
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                modifier = Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 32.dp),
            ) {
                OutlinedButton(onClick = { onTrim(start, end, true) }, enabled = changes) { Text(stringResource(R.string.trim_save_copy)) }
                Button(onClick = { replacing = true }, enabled = changes) { Text(stringResource(R.string.trim_replace)) }
            }
        }
    }
    if (replacing) {
        AlertDialog(
            onDismissRequest = { replacing = false },
            title = { Text(stringResource(R.string.trim_replace_title)) },
            text = { Text(stringResource(R.string.trim_replace_text)) },
            confirmButton = {
                TextButton(onClick = {
                    replacing = false
                    onTrim(start, end, false)
                }) { Text(stringResource(R.string.trim_replace)) }
            },
            dismissButton = { TextButton(onClick = { replacing = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
