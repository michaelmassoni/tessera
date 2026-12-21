package io.github.michaelmassoni.tessera.recorder.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.core.design.TesseraPageTransition
import io.github.michaelmassoni.tessera.core.design.TesseraTextField
import io.github.michaelmassoni.tessera.recorder.R
import io.github.michaelmassoni.tessera.recorder.data.Recording
import io.github.michaelmassoni.tessera.recorder.engine.Durations
import io.github.michaelmassoni.tessera.recorder.engine.Trim
import io.github.michaelmassoni.tessera.recorder.engine.Waveform
import java.util.Locale
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** One recording: its waveform to seek in, play/pause, skip 10 s, speed, rename, share, delete. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerScreen(
    recording: Recording,
    waveform: Waveform?,
    transcript: TranscriptState,
    playback: Playback,
    controls: PlaybackControls,
    actions: RecorderActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
) {
    var renaming by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var trimming by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val duration = playback.durationMs.takeIf { it > 0 } ?: recording.durationMs
    // Trimming opens as a page over the player.
    TesseraPageTransition(
        trimming,
        depth = { if (it) 1 else 0 },
        modifier = modifier,
        onBack = if (trimming) ({ trimming = false }) else null,
        label = "trim",
    ) { shownTrim ->
        if (shownTrim) {
            TrimScreen(
                recording,
                waveform,
                playback,
                controls,
                busy,
                onTrim = { start, end, asCopy ->
                    busy = true
                    actions.trim(recording, start, end, asCopy) { ok ->
                        busy = false
                        if (ok) trimming = false
                    }
                },
                onClose = { trimming = false },
                snackbar = snackbar,
            )
            return@TesseraPageTransition
        }
        val progress = if (duration > 0) playback.positionMs.toFloat() / duration else 0f
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                TopAppBar(
                    title = {},
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(painterResource(DesignR.drawable.ic_arrow_back), contentDescription = stringResource(R.string.back))
                        }
                    },
                    actions = {
                        if (duration > Trim.MIN_MS) {
                            IconButton(onClick = { trimming = true }) {
                                Icon(painterResource(DesignR.drawable.ic_content_cut), contentDescription = stringResource(R.string.trim))
                            }
                        }
                        IconButton(onClick = { actions.share(listOf(recording)) }) {
                            Icon(painterResource(DesignR.drawable.ic_share), contentDescription = stringResource(R.string.share))
                        }
                        IconButton(onClick = { actions.delete(listOf(recording)) }) {
                            Icon(painterResource(DesignR.drawable.ic_delete), contentDescription = stringResource(R.string.delete))
                        }
                        if (transcript is TranscriptState.Done) {
                            Box {
                                IconButton(onClick = { menu = true }) {
                                    Icon(
                                        painterResource(DesignR.drawable.ic_more_vert),
                                        contentDescription = stringResource(R.string.more_options),
                                    )
                                }
                                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                    if (!transcript.transcript.isEmpty) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.copy_transcript)) },
                                            onClick = {
                                                menu = false
                                                actions.copyTranscript(transcript.transcript)
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.share_transcript)) },
                                            onClick = {
                                                menu = false
                                                actions.shareTranscript(recording, transcript.transcript)
                                            },
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.transcribe_again)) },
                                        onClick = {
                                            menu = false
                                            actions.transcribe(recording)
                                        },
                                    )
                                }
                            }
                        }
                    },
                )
            },
        ) { padding ->
            BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
                val pane = transcript != TranscriptState.Unavailable
                // Side by side when there's width to spare (landscape, tablets); stacked on a phone.
                val sideBySide = pane && maxWidth >= 600.dp && maxWidth > maxHeight
                val transcriptPane =
                    @Composable { paneModifier: Modifier ->
                        TranscriptPane(
                            transcript,
                            playback.positionMs,
                            playback.playing,
                            onTranscribe = { actions.transcribe(recording) },
                            onStop = { actions.stopTranscribing(recording) },
                            onOpenSettings = actions::openTranscriptionSettings,
                            onSeek = controls::seekTo,
                            modifier = paneModifier,
                        )
                    }
                when {
                    sideBySide -> {
                        Row(Modifier.fillMaxSize()) {
                            PlayerControls(
                                recording,
                                waveform,
                                playback,
                                controls,
                                duration,
                                progress,
                                true,
                                { renaming = true },
                                Modifier.weight(1f),
                            )
                            transcriptPane(Modifier.weight(1f).fillMaxHeight().padding(end = 16.dp))
                        }
                    }

                    // A transcript to read gets the room; the controls take only what they need.
                    pane && transcript is TranscriptState.Done -> {
                        Column(Modifier.fillMaxSize()) {
                            PlayerControls(recording, waveform, playback, controls, duration, progress, false, { renaming = true })
                            transcriptPane(Modifier.weight(1f).padding(horizontal = 12.dp))
                        }
                    }

                    else -> {
                        Column(Modifier.fillMaxSize()) {
                            PlayerControls(
                                recording,
                                waveform,
                                playback,
                                controls,
                                duration,
                                progress,
                                true,
                                { renaming = true },
                                Modifier.weight(1f),
                            )
                            if (pane) transcriptPane(Modifier)
                        }
                    }
                }
            }
        }
        if (renaming) {
            // The whole name selected, so typing replaces it; the keyboard opens straight away.
            val text = rememberTextFieldState(recording.title, TextRange(0, recording.title.length))
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { focus.requestFocus() }
            AlertDialog(
                onDismissRequest = { renaming = false },
                title = { Text(stringResource(R.string.rename)) },
                text = {
                    TesseraTextField(
                        text,
                        lineLimits = TextFieldLineLimits.SingleLine,
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        renaming = false
                        actions.rename(recording, text.text.toString())
                    }) { Text(stringResource(R.string.save)) }
                },
                dismissButton = { TextButton(onClick = { renaming = false }) { Text(stringResource(R.string.cancel)) } },
            )
        }
    }
}

/**
 * Title, date, the waveform to seek in and the play controls. [fill] spreads them over the
 * height given; otherwise they're packed at the top, under a transcript's worth of room.
 */
@Composable
private fun PlayerControls(
    recording: Recording,
    waveform: Waveform?,
    playback: Playback,
    controls: PlaybackControls,
    duration: Long,
    progress: Float,
    fill: Boolean,
    onRename: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.padding(horizontal = 24.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.clickable(onClick = onRename).padding(vertical = 8.dp),
        ) {
            Text(
                recording.title,
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f, fill = false),
            )
            Icon(
                painterResource(DesignR.drawable.ic_edit),
                contentDescription = stringResource(R.string.rename),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
        Text(
            dateLabel(recording.dateMs),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (fill) Spacer(Modifier.weight(1f)) else Spacer(Modifier.height(16.dp))
        PlayerWaveform(
            waveform,
            progress,
            onSeek = { controls.seekTo((it * duration).toLong()) },
            description =
                stringResource(
                    R.string.waveform_description,
                    Durations.clock(duration),
                    Durations.clock(playback.positionMs),
                ),
            modifier = Modifier.fillMaxWidth().widthIn(max = 720.dp).height(if (fill) 140.dp else 112.dp),
        )
        Row(Modifier.fillMaxWidth().widthIn(max = 720.dp).padding(top = 8.dp)) {
            Text(Durations.clock(playback.positionMs), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Text(
                Durations.clock(duration),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (fill) Spacer(Modifier.weight(1f)) else Spacer(Modifier.height(16.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            IconButton(onClick = { controls.skip(-SKIP_MS) }, modifier = Modifier.size(56.dp)) {
                Icon(
                    painterResource(DesignR.drawable.ic_replay_10),
                    contentDescription = stringResource(R.string.back_10),
                    modifier = Modifier.size(32.dp),
                )
            }
            FilledIconButton(onClick = controls::toggle, modifier = Modifier.size(88.dp)) {
                Icon(
                    painterResource(if (playback.playing) DesignR.drawable.ic_pause_filled else DesignR.drawable.ic_play_arrow_filled),
                    contentDescription = stringResource(if (playback.playing) R.string.pause else R.string.play),
                    modifier = Modifier.size(40.dp),
                )
            }
            IconButton(onClick = { controls.skip(SKIP_MS) }, modifier = Modifier.size(56.dp)) {
                Icon(
                    painterResource(DesignR.drawable.ic_forward_10),
                    contentDescription = stringResource(R.string.forward_10),
                    modifier = Modifier.size(32.dp),
                )
            }
        }
        TextButton(onClick = controls::nextSpeed, modifier = Modifier.padding(top = 16.dp, bottom = if (fill) 32.dp else 8.dp)) {
            Icon(painterResource(DesignR.drawable.ic_speed), contentDescription = null, modifier = Modifier.size(20.dp))
            Text(
                stringResource(R.string.speed, speedLabel(playback.speed)),
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}

/** "1×", "1.25×", "0.5×". */
internal fun speedLabel(speed: Float): String {
    val text = if (speed % 1f == 0f) speed.toInt().toString() else "%.2f".format(Locale.ROOT, speed).trimEnd('0')
    return "$text×"
}

private const val SKIP_MS = 10_000L
