package io.github.michaelmassoni.tessera.recorder.service

import android.Manifest
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import io.github.michaelmassoni.tessera.recorder.MainActivity
import io.github.michaelmassoni.tessera.recorder.R
import io.github.michaelmassoni.tessera.recorder.data.Recordings
import io.github.michaelmassoni.tessera.recorder.data.SpeechModel
import io.github.michaelmassoni.tessera.recorder.data.Transcriber
import io.github.michaelmassoni.tessera.recorder.data.Transcription
import io.github.michaelmassoni.tessera.recorder.data.Whisper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What transcription is doing, for the player and Settings. */
data class SpeechStatus(
    /** Percent of the model downloaded, while it downloads. */
    val downloading: Int? = null,
    val downloadFailed: Boolean = false,
    /** Recordings waiting, in order; the first is being transcribed when [working]. */
    val queue: List<Long> = emptyList(),
    val working: Boolean = false,
    /** Percent done of the recording being transcribed. */
    val progress: Int = 0,
)

/**
 * Downloads the speech model and transcribes recordings, one at a time, in the background
 * (docs/recorder.md, "When recordings are transcribed"). The queue is kept in preferences, so a
 * recording queued while the service couldn't start, or cut off when the app was killed, is
 * picked up the next time the app opens ([resume]).
 */
class SpeechService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var worker: Job? = null
    private var downloadWanted = false

    @Volatile private var downloadCancelled = false

    @Volatile private var transcriber: Transcriber? = null

    /** The latest start: stopping with it fails if another came in meanwhile, which keeps the service going. */
    private var lastStartId = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        lastStartId = startId
        // Every start must be followed by startForeground, even one that only cancels.
        val download = intent?.action == ACTION_DOWNLOAD || intent?.action == ACTION_CANCEL_DOWNLOAD
        goForeground(notification(getString(R.string.transcribe_starting), null), transcribing = !download)
        when (intent?.action) {
            ACTION_DOWNLOAD -> {
                downloadWanted = true
                downloadCancelled = false
            }

            ACTION_CANCEL_DOWNLOAD -> {
                downloadCancelled = true
            }

            ACTION_CANCEL -> {
                // The notification's Cancel names no recording: it means the one being transcribed.
                val current = queue(this).firstOrNull().takeIf { _status.value.working }
                val id = intent.getLongExtra(EXTRA_ID, -1).takeIf { it >= 0 } ?: current
                if (id != null) cancel(this, id)
                if (id != null && id == current) transcriber?.cancel()
            }
        }
        if (worker?.isActive != true) worker = scope.launch { work() }
        return START_NOT_STICKY
    }

    // Android 15+ limits how long a dataSync or mediaProcessing service may run (six hours a day).
    override fun onTimeout(
        startId: Int,
        fgsType: Int,
    ) {
        downloadCancelled = true
        transcriber?.cancel()
        stopSelf()
    }

    override fun onDestroy() {
        transcriber?.cancel()
        scope.cancel()
        _status.update { it.copy(working = false, downloading = null) }
        super.onDestroy()
    }

    private suspend fun work() {
        val model = SpeechModel(this)
        do {
            if (downloadWanted) {
                downloadWanted = false
                download(model)
            }
            if (model.installed) transcribeQueue(model)
        } while (downloadWanted)
        _status.update { it.copy(working = false) }
        withContext(Dispatchers.Main) {
            // A start that came in after the queue ran dry: go round again rather than stop.
            if (stopSelfResult(lastStartId)) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                worker = scope.launch { work() }
            }
        }
    }

    private fun download(model: SpeechModel) {
        _status.update { it.copy(downloading = 0, downloadFailed = false) }
        val result =
            model.download(cancelled = { downloadCancelled }) { percent ->
                _status.update { it.copy(downloading = percent) }
                update(getString(R.string.downloading_model_progress, percent), percent, cancelDownload = true)
            }
        _status.update { it.copy(downloading = null, downloadFailed = result == SpeechModel.Result.Failed) }
        if (result != SpeechModel.Result.Done) Transcription.setEnabled(this, false)
    }

    private suspend fun transcribeQueue(model: SpeechModel) {
        val recordings = Recordings(this)
        var whisper: Whisper? = null
        try {
            while (scope.isActive) {
                val id = queue(this).firstOrNull() ?: break
                val recording = recordings.get(id)
                if (recording == null) {
                    cancel(this, id)
                    continue
                }
                if (whisper == null) {
                    whisper = Whisper.load(model.file)
                    if (whisper == null) {
                        // A model that won't load won't load for the next recording either.
                        setQueue(this, emptyList())
                        break
                    }
                }
                val job = Transcriber(this, whisper)
                transcriber = job
                _status.update { it.copy(working = true, progress = 0) }
                goForeground(notification(getString(R.string.transcribing_progress, recording.title, 0), 0), transcribing = true)
                val ticker =
                    scope.launch {
                        while (isActive) {
                            val p = job.progress
                            _status.update { it.copy(progress = p) }
                            update(getString(R.string.transcribing_progress, recording.title, p), p, cancelDownload = false)
                            delay(TICK_MS)
                        }
                    }
                // Before it starts: a trim meanwhile makes it other audio, which this isn't the transcript of.
                val key = recordings.audioKey(recording.uri)
                val transcript = if (key == null) null else job.run(recording.uri, recording.durationMs)
                ticker.cancel()
                transcriber = null
                if (key != null && transcript != null) {
                    recordings.saveTranscript(recording, key, transcript)
                    _finished.tryEmit(id)
                }
                // Done, cancelled or failed: either way it leaves the queue (trying again would fail again).
                cancel(this, id)
                _status.update { it.copy(working = false, progress = 0) }
            }
        } finally {
            whisper?.close()
        }
    }

    private fun goForeground(
        notification: Notification,
        transcribing: Boolean = false,
    ) {
        val type =
            if (transcribing && Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            }
        startForeground(NOTIFICATION_ID, notification, type)
    }

    private fun update(
        text: String,
        percent: Int,
        cancelDownload: Boolean,
    ) {
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, notification(text, percent, cancelDownload))
    }

    private fun notification(
        text: String,
        percent: Int?,
        cancelDownload: Boolean = false,
    ): Notification {
        val open =
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE,
            )
        val cancel =
            PendingIntent.getService(
                this,
                if (cancelDownload) 2 else 1,
                Intent(this, SpeechService::class.java).setAction(if (cancelDownload) ACTION_CANCEL_DOWNLOAD else ACTION_CANCEL),
                PendingIntent.FLAG_IMMUTABLE,
            )
        return NotificationCompat
            .Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_tile)
            .setContentTitle(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(open)
            .setProgress(100, percent ?: 0, percent == null)
            .addAction(0, getString(R.string.cancel), cancel)
            .build()
    }

    companion object {
        private const val CHANNEL = "transcription"
        private const val NOTIFICATION_ID = 2
        private const val TICK_MS = 1_000L
        private const val PREFS = "transcription"
        private const val KEY_QUEUE = "queue"
        private const val ACTION_DOWNLOAD = "download"
        private const val ACTION_CANCEL_DOWNLOAD = "cancel_download"
        private const val ACTION_CANCEL = "cancel"
        private const val ACTION_RUN = "run"
        private const val EXTRA_ID = "id"

        private val _status = MutableStateFlow(SpeechStatus())
        val status: StateFlow<SpeechStatus> = _status.asStateFlow()

        private val _finished = MutableSharedFlow<Long>(extraBufferCapacity = 8)

        /** The id of each recording whose transcript was just saved. */
        val finished: SharedFlow<Long> = _finished.asSharedFlow()

        /** Starts the model download. */
        fun download(context: Context) = start(context, ACTION_DOWNLOAD)

        fun cancelDownload(context: Context) = start(context, ACTION_CANCEL_DOWNLOAD)

        /** Queues [id] for transcription and starts on it if Android allows. */
        fun transcribe(
            context: Context,
            id: Long,
        ) {
            val queue = queue(context)
            if (id !in queue) setQueue(context, queue + id)
            start(context, ACTION_RUN)
        }

        /** Takes [id] off the queue (a running transcription is stopped by [stop]). */
        fun cancel(
            context: Context,
            id: Long,
        ) {
            setQueue(context, queue(context) - id)
        }

        /** Stops transcribing [id] (or takes it off the queue). */
        fun stop(
            context: Context,
            id: Long,
        ) {
            if (_status.value.working && queue(context).firstOrNull() == id) {
                start(context, ACTION_CANCEL) { putExtra(EXTRA_ID, id) }
            } else {
                cancel(context, id)
            }
        }

        /** Empties the queue and stops what's running: the model was removed. */
        fun clear(context: Context) {
            val current = queue(context).firstOrNull()
            setQueue(context, emptyList())
            if (_status.value.working && current != null) start(context, ACTION_CANCEL) { putExtra(EXTRA_ID, current) }
        }

        /** Picks up recordings left in the queue (the app was killed, or couldn't start the service). */
        fun resume(context: Context) {
            _status.update { it.copy(queue = queue(context)) }
            if (queue(context).isNotEmpty() && SpeechModel(context).installed) start(context, ACTION_RUN)
        }

        fun ensureChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL) != null) return
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.channel_transcription), NotificationManager.IMPORTANCE_LOW),
            )
        }

        private fun start(
            context: Context,
            action: String,
            extras: Intent.() -> Unit = {},
        ) {
            ensureChannel(context)
            val intent = Intent(context, SpeechService::class.java).setAction(action).apply(extras)
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (_: ForegroundServiceStartNotAllowedException) {
                // In the background: the queue is kept, and resume() starts it when the app opens.
            }
        }

        private fun queue(context: Context): List<Long> =
            context
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_QUEUE, "")
                .orEmpty()
                .split(',')
                .mapNotNull { it.toLongOrNull() }

        private fun setQueue(
            context: Context,
            queue: List<Long>,
        ) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putString(KEY_QUEUE, queue.joinToString(",")) }
            _status.update { it.copy(queue = queue) }
        }
    }
}
