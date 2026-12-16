package io.github.michaelmassoni.tessera.recorder.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.recorder.R
import io.github.michaelmassoni.tessera.recorder.engine.Durations

/**
 * The player's Transcript section (docs/recorder.md, "In the player"): a button to transcribe,
 * progress while it runs, then the segments, the one playing highlighted, each a tap to play from.
 */
@Composable
internal fun TranscriptPane(
    state: TranscriptState,
    positionMs: Long,
    playing: Boolean,
    onTranscribe: () -> Unit,
    onStop: () -> Unit,
    onOpenSettings: () -> Unit,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    when (state) {
        TranscriptState.Unavailable -> {
            return
        }

        is TranscriptState.Done -> {
            val transcript = state.transcript
            if (transcript.isEmpty) {
                Message(stringResource(R.string.no_speech), modifier)
                return
            }
            val current = transcript.indexAt(positionMs)
            val list = rememberLazyListState()
            // Follows playback, a line at a time; scrolling by hand is left alone while paused.
            LaunchedEffect(current, playing) { if (playing && current >= 0) list.animateScrollToItem(current, -120) }
            LazyColumn(
                state = list,
                contentPadding = PaddingValues(vertical = 8.dp),
                modifier = modifier.fillMaxWidth(),
            ) {
                itemsIndexed(transcript.segments, key = { i, _ -> i }) { i, segment ->
                    val time = Durations.clock(segment.startMs)
                    val highlight = i == current
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .background(
                                    if (highlight) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                                    MaterialTheme.shapes.medium,
                                ).clickable(onClickLabel = stringResource(R.string.play_from, time)) { onSeek(segment.startMs) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Text(
                            time,
                            style = MaterialTheme.typography.labelLarge,
                            color =
                                if (highlight) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            modifier = Modifier.padding(top = 2.dp).widthIn(min = 40.dp),
                        )
                        Text(
                            segment.text.trim(),
                            style = MaterialTheme.typography.bodyLarge,
                            color =
                                if (highlight) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }

        is TranscriptState.Working -> {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = modifier.fillMaxWidth().padding(24.dp),
            ) {
                // Announced at 25% steps, not every percent: TalkBack reads the description, which changes less often.
                val announced = stringResource(R.string.transcribing, state.percent / 25 * 25)
                Text(
                    stringResource(R.string.transcribing, state.percent),
                    style = MaterialTheme.typography.titleMedium,
                    modifier =
                        Modifier.semantics {
                            liveRegion = LiveRegionMode.Polite
                            contentDescription = announced
                        },
                )
                LinearProgressIndicator(
                    progress = { state.percent / 100f },
                    modifier = Modifier.fillMaxWidth().widthIn(max = 480.dp),
                )
                TextButton(onClick = onStop) { Text(stringResource(R.string.stop_transcribing)) }
            }
        }

        TranscriptState.Queued -> {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = modifier.fillMaxWidth().padding(24.dp),
            ) {
                Text(stringResource(R.string.transcribe_queued), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = onStop) { Text(stringResource(R.string.cancel)) }
            }
        }

        TranscriptState.None -> {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier.fillMaxWidth().padding(24.dp)) {
                Button(onClick = onTranscribe) { Text(stringResource(R.string.transcribe)) }
            }
        }

        TranscriptState.NeedsModel -> {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier.fillMaxWidth().padding(24.dp)) {
                OutlinedButton(onClick = onOpenSettings) { Text(stringResource(R.string.transcribe_needs_model)) }
            }
        }
    }
}

@Composable
private fun Message(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = modifier.fillMaxWidth().padding(24.dp),
    )
}
