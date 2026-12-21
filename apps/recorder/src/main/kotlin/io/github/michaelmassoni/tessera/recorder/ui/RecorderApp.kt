package io.github.michaelmassoni.tessera.recorder.ui

import androidx.activity.compose.BackHandler
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.github.michaelmassoni.tessera.core.design.TesseraPageTransition
import io.github.michaelmassoni.tessera.recorder.data.Recording
import io.github.michaelmassoni.tessera.recorder.engine.RecorderState
import io.github.michaelmassoni.tessera.recorder.engine.Transcript
import io.github.michaelmassoni.tessera.recorder.engine.Waveform
import io.github.michaelmassoni.tessera.recorder.service.SpeechStatus

data class RecorderUi(
    val recordings: List<Recording> = emptyList(),
    val loaded: Boolean = false,
    val state: RecorderState = RecorderState.Idle,
    val live: FloatArray = FloatArray(0),
    /** Saved transcripts by recording id. */
    val transcripts: Map<Long, Transcript> = emptyMap(),
    val speech: SpeechStatus = SpeechStatus(),
    /** Whether this phone can transcribe (it has the native library). */
    val canTranscribe: Boolean = false,
    val modelInstalled: Boolean = false,
)

/** The player's Transcript section for one recording (docs/recorder.md, "In the player"). */
sealed interface TranscriptState {
    /** This phone can't transcribe: no section. */
    data object Unavailable : TranscriptState

    data object NeedsModel : TranscriptState

    data object None : TranscriptState

    data object Queued : TranscriptState

    data class Working(
        val percent: Int,
    ) : TranscriptState

    data class Done(
        val transcript: Transcript,
    ) : TranscriptState
}

/** What the Transcript section shows for [id]. */
fun RecorderUi.transcriptState(id: Long): TranscriptState {
    val queue = speech.queue
    return when {
        !canTranscribe -> {
            TranscriptState.Unavailable
        }

        speech.working && queue.firstOrNull() == id -> {
            TranscriptState.Working(speech.progress)
        }

        id in queue -> {
            TranscriptState.Queued
        }

        else -> {
            transcripts[id]?.let { TranscriptState.Done(it) }
                ?: if (modelInstalled) TranscriptState.None else TranscriptState.NeedsModel
        }
    }
}

/** What the screens ask for. */
interface RecorderActions {
    fun record()

    fun pause()

    fun resume()

    fun stop()

    fun discard()

    fun rename(
        recording: Recording,
        title: String,
    )

    /** Moves to the trash; the list offers Undo. */
    fun delete(recordings: List<Recording>)

    fun share(recordings: List<Recording>)

    fun openSettings()

    fun waveform(recording: Recording): Waveform?

    /** Queues [recording] for transcription (again, if it has a transcript). */
    fun transcribe(recording: Recording) = Unit

    fun stopTranscribing(recording: Recording) = Unit

    /** Settings > Transcription, to turn it on. */
    fun openTranscriptionSettings() = Unit

    fun copyTranscript(transcript: Transcript) = Unit

    fun shareTranscript(
        recording: Recording,
        transcript: Transcript,
    ) = Unit

    /** Trims [recording] to [startMs]..[endMs], into a new recording or over it; [done] says whether it worked. */
    fun trim(
        recording: Recording,
        startMs: Long,
        endMs: Long,
        asCopy: Boolean,
        done: (Boolean) -> Unit,
    ) = done(false)
}

/** The player's side of playback, so previews can stand in for MediaPlayer. */
data class Playback(
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val playing: Boolean = false,
    val speed: Float = 1f,
)

interface PlaybackControls {
    fun toggle()

    fun seekTo(ms: Long)

    fun skip(byMs: Long)

    fun nextSpeed()
}

/**
 * The app: the list, the Recording screen while recording, and the player. [showRecording] is
 * set when the notification is tapped; [player] gives the playback for an open recording.
 */
@Composable
fun RecorderApp(
    ui: RecorderUi,
    actions: RecorderActions,
    snackbar: SnackbarHostState,
    showRecording: Int,
    player: @Composable (Recording, @Composable (Playback, PlaybackControls) -> Unit) -> Unit,
    modifier: Modifier = Modifier,
) {
    var recordingOpen by rememberSaveable { mutableStateOf(false) }
    var openId by rememberSaveable { mutableStateOf<Long?>(null) }
    val active = ui.state is RecorderState.Active
    // Asked for before the service has started (the tile, a shortcut): it shows once recording is on.
    LaunchedEffect(showRecording) { if (showRecording > 0) recordingOpen = true }
    // Stopped (here, from the notification or the tile): back to the list.
    LaunchedEffect(active) { if (!active) recordingOpen = false }
    val open = ui.recordings.firstOrNull { it.id == openId }
    LaunchedEffect(open, ui.loaded) { if (ui.loaded && open == null) openId = null }

    // The list leaves composition while a page is shown: this keeps its scroll and search for the way back.
    val saveable = rememberSaveableStateHolder()
    // The recording or a recording's player open over the list. Each page keeps what it was shown
    // with while it slides away (a stopped recording, a closed player).
    val recording = (ui.state as? RecorderState.Active)?.takeIf { recordingOpen }
    TesseraPageTransition(
        RecorderPage(recording, open),
        depth = { if (it.recording != null || it.open != null) 1 else 0 },
        modifier = modifier,
        onBack =
            when {
                recording != null -> ({ recordingOpen = false })
                open != null -> ({ openId = null })
                else -> null
            },
        contentKey = RecorderPage::key,
        label = "page",
    ) { page ->
        val shownRecording = page.recording
        val shownOpen = page.open
        when {
            shownRecording != null -> {
                // A page closed for good starts fresh next time.
                DisposableEffect(Unit) { onDispose { saveable.removeState(RECORDING_KEY) } }
                saveable.SaveableStateProvider(RECORDING_KEY) {
                    RecordingScreen(shownRecording, ui.live, actions, onBack = { recordingOpen = false })
                }
            }

            shownOpen != null -> {
                val key = playerKey(shownOpen.id)
                DisposableEffect(key) { onDispose { saveable.removeState(key) } }
                saveable.SaveableStateProvider(key) {
                    player(shownOpen) { playback, controls ->
                        PlayerScreen(
                            shownOpen,
                            actions.waveform(shownOpen),
                            ui.transcriptState(shownOpen.id),
                            playback,
                            controls,
                            actions,
                            onBack = { openId = null },
                            snackbar = snackbar,
                        )
                    }
                }
            }

            else -> {
                saveable.SaveableStateProvider(LIST_KEY) {
                    ListScreen(
                        ui,
                        actions,
                        snackbar,
                        onOpen = { openId = it.id },
                        onShowRecording = { recordingOpen = true },
                        onRecord = {
                            actions.record()
                            recordingOpen = true
                        },
                    )
                }
            }
        }
    }
}

// What the app shows: the recording in progress, a recording's player, or (neither) the list.
private data class RecorderPage(
    val recording: RecorderState.Active?,
    val open: Recording?,
) {
    val key: String
        get() =
            when {
                recording != null -> RECORDING_KEY
                open != null -> playerKey(open.id)
                else -> LIST_KEY
            }
}

private const val LIST_KEY = "list"
private const val RECORDING_KEY = "recording"

/** The saved-state key of a recording's player page. */
internal fun playerKey(id: Long): String = "player:$id"
