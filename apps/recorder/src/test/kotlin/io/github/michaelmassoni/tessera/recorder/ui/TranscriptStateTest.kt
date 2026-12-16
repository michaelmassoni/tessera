package io.github.michaelmassoni.tessera.recorder.ui

import io.github.michaelmassoni.tessera.recorder.engine.Segment
import io.github.michaelmassoni.tessera.recorder.engine.Transcript
import io.github.michaelmassoni.tessera.recorder.service.SpeechStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class TranscriptStateTest {
    private val done = Transcript(listOf(Segment(0, 1, "hi")))
    private val ui = RecorderUi(canTranscribe = true, modelInstalled = true, transcripts = mapOf(1L to done))

    @Test fun `no section on a phone that can't transcribe`() {
        assertEquals(TranscriptState.Unavailable, ui.copy(canTranscribe = false).transcriptState(1))
    }

    @Test fun `a transcript, or a button to make one`() {
        assertEquals(TranscriptState.Done(done), ui.transcriptState(1))
        assertEquals(TranscriptState.None, ui.transcriptState(2))
        assertEquals(TranscriptState.NeedsModel, ui.copy(modelInstalled = false).transcriptState(2))
    }

    @Test fun `the first in the queue is working, the rest wait`() {
        val busy = ui.copy(speech = SpeechStatus(queue = listOf(1, 2), working = true, progress = 30))
        assertEquals(TranscriptState.Working(30), busy.transcriptState(1))
        assertEquals(TranscriptState.Queued, busy.transcriptState(2))
        // Queued but the service hasn't started (the app was in the background).
        assertEquals(TranscriptState.Queued, ui.copy(speech = SpeechStatus(queue = listOf(1))).transcriptState(1))
    }
}
