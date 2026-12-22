# Recorder: spec

Package `io.github.michaelmassoni.tessera.recorder`. Status: v0.1 (2026-11-23).

## Goals

A voice recorder in the spirit of Pixel Recorder: one big button to start, a live waveform while
it records, and a list of recordings to play back, rename, share and delete. Recording carries on
with the screen off or in another app. Offline: the one network use is the speech model download for transcription (0.4), when asked for.

Out of scope for v0.1: transcription (came in 0.4, below), cutting out the middle (trimming came in 0.3), noise reduction, recording calls (Android
doesn't allow it), widgets.

## Where recordings live

In the shared `Recordings/Tessera` folder (MediaStore `Audio`, `RELATIVE_PATH`), so they show up in
Files, other players, and whatever backs up or syncs the phone (Syncthing to a NAS, say). The app
needs no storage permission to create, rename and delete its own recordings.

- Format: AAC in an `.m4a` file, which every phone, computer and player opens.
- Quality (Settings): **Standard** (mono, 44.1 kHz, 128 kbit/s, about 1 MB a minute) or **High**
  (stereo, 48 kHz, 256 kbit/s).
- Name: "Recording 23 Nov 10.42" (the locale's date and time; the colon a file name can't hold
  becomes a dot), renamable. The file name is the title; a clash gets " (2)".
- While recording, the file is pending (`IS_PENDING`), so other apps don't see a half-written
  file. If the app dies mid-recording, Android's media server still closes the
  file properly, and the next start publishes it (without a waveform); one that won't open is
  deleted and the person told.
- Delete moves a recording to the system trash (`IS_TRASHED`, 30 days) with Undo.
- Recordings made before a reinstall belong to the old install as far as Android is concerned;
  v0.1 doesn't list them (they're still in the folder, playable from Files).
- Tessera backups don't include recordings (they're ordinary files in a shared folder already), only
  the settings and the transcripts (below).

The waveform of each recording is kept beside it in the app's own storage (`waveforms/<id>.bin`, one
byte per 50 ms, about 70 KB an hour), so the player draws it without decoding the audio. A
recording without one (deleted app data) shows a plain progress bar. Backups leave waveforms out: the id
is MediaStore's, which means nothing on another phone.

## Screens

- **Recordings (home):** the list, newest first, in a large title layout: title, date and time,
  duration. Search by title. Tap to play; long-press to select (share, delete). Empty state: "Tap
  the button to record". A large **Record** FAB.
- **Recording:** full screen while recording: elapsed time (large), scrolling live waveform,
  buttons **Pause/Resume**, **Stop** (saves) and **Discard** (asks first). Back leaves it recording
  (the notification brings it back); the home list shows a "Recording 3:12" bar to return.
- **Player:** title (tap to rename), date, the recording's waveform with the played part
  coloured, drag or tap the waveform to seek, play/pause, back 10 s / forward 10 s, speed (0.5×,
  0.75×, 1×, 1.25×, 1.5×, 2×), trim (0.3), share, delete. Playback stops when leaving the player.
- **Settings:** quality; the shared Tessera settings (theme, icon, backup).

## Recording in the background

A foreground service of type `microphone` holds the recorder. It's started only from the app's
own activity (Android 14+ doesn't allow starting a microphone service from the background).

- Notification (ongoing, no sound or vibration, in the main section so its buttons show):
  "Recording · 3:12", actions **Pause/Resume** and **Stop**. Tap to open the Recording screen. On
  the lock screen too.
- **Quick Settings tile** "Record": opens the app recording (a tile may not start a microphone
  service itself), or stops the recording that's running.
- **App shortcut** (long-press the icon): "New recording".
- Phone calls: Android silences the microphone for other apps during a call. The recording carries
  on (that stretch is silent) and the notification says a call has the microphone; pausing
  itself could leave it paused if Android never says the microphone is back.
- Low storage: stops and saves when less than 50 MB is free, and says why.

## First run

Welcome; Microphone (required, the app can't work without it); Notifications (for the
recording notification; optional); restore.

## Permissions

| Permission | Why |
|------------|-----|
| `RECORD_AUDIO` | Recording |
| `POST_NOTIFICATIONS` | The notification while recording (Android requires one for the service) |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MICROPHONE` | Keep recording with the screen off or in another app |

No storage permission (MediaStore lets the app manage its own files), no network (until 0.4: transcription downloads its speech model once, below).

## Engine (pure Kotlin, unit tested)

Default titles and file names (with clash numbering), duration formatting, the waveform's level
scale (MediaRecorder amplitude to 0..255, logarithmic so speech fills the height) and its
downsampling to the width shown, the sidecar file format, and the recording's timing across
pauses.

## Accessibility

The record button announces "Record" / "Stop recording"; elapsed time is a live region every 10 s,
not every second. The waveform has a description ("Waveform, 3 minutes 12 seconds, at 1:05") and
seeking works with the play controls for those who can't drag. 48 dp targets; text to 200%.

## Trim (0.3)

The player's **Trim** button (shown for recordings over a second long) opens the trim screen: the
waveform with the part kept in the accent colour and the cut parts faint, and a Material range
slider under it to set the start and end (each end is a separate TalkBack slider, "Range start"
and "Range end"). The times of both ends and the length kept show under it. Play plays the
selection from its start and stops at its end. The result is at least a second long
(`Trim.clamp`).

- **Save as copy** writes a new recording, "Recording 23 Nov 10.42 (trimmed)", beside the original.
- **Replace** asks first ("The parts outside the selection are deleted. This can't be undone."),
  then writes over the original, which keeps its name and place in the list.

The cut doesn't re-encode: `MediaExtractor` reads the AAC frames and `MediaMuxer` copies those that
start inside the range into a new MP4, so it's fast, loses no quality and needs no new
dependency. Every AAC frame stands alone, so the cut lands within one frame (about 23 ms) of the
chosen time. The result goes to a cache file first; only once it's complete is it copied into the
new recording or over the original, so a failure leaves the original untouched ("Couldn't trim
this recording"). The waveform sidecar is cut to the same range (`Trim.waveform`), and the player
reloads a replaced recording (its size changed).

**0.3.1:** the trim handles are kept out of Android's back gesture, so a handle at the screen's edge
can be dragged inwards.

## Transcription (0.4)

Agreed with the maintainer on 2026-12-16 (docs/decisions.md): recordings are transcribed on the
phone with [whisper.cpp](https://github.com/ggml-org/whisper.cpp) (MIT), built from source. Audio
never leaves the phone. The speech model is downloaded once, when transcription is turned on; that
download is Recorder's only network use.

### Turning it on

- **Settings > Transcription:** "Transcribe recordings", off by default. Turning it on asks first:
  "Download the speech model? 57 MB, once, from Hugging Face. Transcription then runs on this
  phone, and recordings never leave it." **Download** / **Cancel**.
- The download runs in a foreground service with a progress notification ("Downloading the speech
  model · 40%", Cancel), and the Settings row shows the same progress. It resumes where it stopped
  (HTTP range), and the finished file must match the pinned SHA-256 before it's used; a mismatch is
  deleted and the row says "Download failed. Try again".
- The model: `ggml-base.en-q5_1.bin` (59,721,011 bytes) at a pinned Hugging Face revision
  (`SpeechModel`). English only: other languages come out as poor English.
- Tessera backups leave the model out (`files/models/`), and restoring one leaves an installed model
  alone. Restored on a phone without it, the switch shows off, and turning it on offers the download.
- **Remove speech model** frees the space and turns transcription off.
- A phone whose CPU has no build of the library (32-bit ARM, x86) shows "Transcription isn't
  available on this phone" instead of the switch.

### When recordings are transcribed

- With transcription on, a recording is transcribed after Stop, in the background. Older
  recordings, and any made while it was off, have a **Transcribe** button in the player.
- One at a time, in a foreground service (`mediaProcessing` on Android 15+, `dataSync` before),
  queued in order. Notification: "Transcribing Recording 23 Nov 10.42 · 40%", with Cancel.
- If Android won't let the service start (the app was in the background when a recording stopped
  from the notification), the recording stays queued and starts the next time the app opens.
- If the app is killed mid-way, the partial result is thrown away and the recording is queued again.

### How (`engine`, unit tested where it's plain Kotlin)

- `AudioDecoder` (MediaExtractor and MediaCodec) decodes the recording to 16-bit PCM, mixes it down
  to mono and `Resampler` brings it to 16 kHz, Whisper's rate.
- Audio goes to Whisper in pieces of about five minutes (memory stays near 20 MB however long the
  recording is). `Chunks` cuts each piece at the quietest moment of the last 20 seconds before
  the five-minute mark, so a word is rarely cut in half. Whisper's state carries over between
  pieces, so the text before is the context for the next.
- Four threads; greedy decoding; timestamps per segment.
- Speed depends on the phone; on a recent Pixel it should run several times faster than real time.

### Where transcripts live

In the app's own storage, one segment a line: start ms, end ms and the text, tab-separated
(`Transcript`). They're in Tessera backups, as making them again takes long.

A transcript is filed under what identifies its audio: `transcripts/<size>-<SHA-256>.tsv`
(`AudioKey`, `TranscriptStore`). So it shows only on that very audio, whatever the file is called and
on any phone, and one whose recording isn't there is kept until it appears. Only a recording exactly
as big as a transcript's is read to compare, once: an index in `no_backup/` remembers each
recording's key for as long as its size and date stay the same.

- **Other phones and reinstalls:** Android shows Recorder only the recordings this install made
  (above). A transcript restored on another phone, or after a reinstall, is therefore kept but has no
  recording to show on, even when the file has been copied over.
- **Up to 1.0.1** transcripts and waveforms were filed by MediaStore's id, and both were in backups. Those
  on the phone at the update are moved over. A transcript in an old backup could be about any phone's
  recording with that id, so it's shown only if the waveform that came with it is identical to the one
  this phone kept for that recording (and isn't near-silent or under 3 seconds). Otherwise it's kept,
  not shown, and the recording can be transcribed again.
- Nothing cleans up transcripts whose recording is gone: it can't be told apart from one still to be copied.

Trim cuts and shifts the transcript with the audio (`Transcript.trim`); a segment that straddles a
cut is kept, clipped to it. A recording that's trashed keeps its transcript.

### In the player

- Under the controls, a **Transcript** section:
  - None yet: **Transcribe** (or, without the model, "Turn on transcription in Settings", which opens
    it).
  - Queued or running: "Transcribing · 40%" with a progress bar and **Cancel**.
  - Done: the segments, each with its start time. The segment being played is highlighted; tap one
    to play from there. An empty result says "No speech found".
- The top bar's menu adds **Copy transcript**, **Share transcript** (plain text, a paragraph after
  each pause of over 1.5 s) and **Transcribe again**.

### In the list

Search matches transcripts as well as titles. A recording matched by its transcript shows the
matching words under its title.

### Accessibility

Each segment is one TalkBack item: "1:05, <text>", with the click label "Play from 1:05". Progress
is announced at 25% steps, not every percent.

### Permissions added

| Permission | Why |
|------------|-----|
| `INTERNET` | The one-off model download, only after the person asks for it |
| `FOREGROUND_SERVICE_DATA_SYNC` | The model download, and transcribing before Android 15 |
| `FOREGROUND_SERVICE_MEDIA_PROCESSING` | Transcribing (Android 15+) |
