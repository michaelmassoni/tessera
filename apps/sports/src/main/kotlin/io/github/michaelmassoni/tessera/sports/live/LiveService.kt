package io.github.michaelmassoni.tessera.sports.live

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import io.github.michaelmassoni.tessera.sports.R
import io.github.michaelmassoni.tessera.sports.engine.Game
import io.github.michaelmassoni.tessera.sports.engine.GameState
import io.github.michaelmassoni.tessera.sports.engine.LiveSchedule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Watches the followed games while one is live, as a foreground service: WorkManager's job quota
 * and Android freezing a cached app left the score minutes behind (docs/sports.md, Refreshing).
 * Its notification is the live score itself, so it adds nothing to the shade. It checks every
 * 15 s with the screen on, every minute with it off and straight away when the phone wakes, and
 * stops when no followed game is live, leaving the final scores and handing back to [LiveWorker].
 */
class LiveService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var watch: Job? = null

    /** The game whose notification keeps the service in the foreground ([PLACEHOLDER] before the first check). */
    private var foreground: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        if (watch?.isActive == true) {
            poke()
            return START_NOT_STICKY
        }
        if (!enterForeground()) {
            stopSelf()
            return START_NOT_STICKY
        }
        running = true
        // WorkManager comes back now and then in case Android stops the service.
        LiveGames.schedule(this, LiveSchedule.BACKSTOP_MS)
        watch = scope.launch { watch() }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        scope.cancel()
        super.onDestroy()
    }

    /** Shows a notification within the few seconds Android allows: the last score, or "Updating" in a new process. */
    private fun enterForeground(): Boolean {
        val id =
            LiveGames.latest
                ?.first
                ?.firstOrNull { it.state == GameState.Live && LiveGames.posted[it.id] != null }
                ?.id
        val notification = id?.let { LiveGames.posted[it] }
        return if (id != null && notification != null) promote(id, notification) else promote(PLACEHOLDER, placeholder())
    }

    private fun placeholder(): Notification {
        LiveGames.ensureChannel(this)
        return Notification
            .Builder(this, LiveGames.CHANNEL)
            .setSmallIcon(R.drawable.ic_refresh)
            .setContentTitle(getString(R.string.live_updating))
            .setOngoing(true)
            .build()
    }

    private fun promote(
        id: String,
        notification: Notification,
    ): Boolean =
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(id.hashCode(), notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(id.hashCode(), notification)
            }
            foreground = id
            true
        } catch (e: IllegalStateException) {
            // ForegroundServiceStartNotAllowedException and friends: WorkManager carries on instead.
            Log.w(TAG, "Couldn't watch in the foreground", e)
            false
        }

    private suspend fun watch() {
        val check = LiveCheck(applicationContext)
        LiveWake.start(this)
        while (true) {
            val follows = check.follows()
            if (follows == null) {
                LiveGames.stop(this)
                return
            }
            val now = System.currentTimeMillis()
            val found = runCatching { check.fetch(follows, now) }.getOrNull()
            if (found != null) {
                check.post(found.live + found.ended, found.followed, now, refresh = false)
                LiveGames.setLive(this, found.live)
                if (!follow(found.live)) break
            }
            // Offline: keep the last score and try again on the usual beat.
            withTimeoutOrNull(LiveSchedule.serviceInterval(LiveWake.screenOn(this))) { pokes.receive() }
        }
        finish()
    }

    /** Keeps a live game's notification in the foreground; false once none is live. */
    private fun follow(live: List<Game>): Boolean {
        val next = LiveSchedule.foreground(foreground, live.map { it.id }) ?: return false
        if (next != foreground) {
            val previous = foreground
            LiveGames.posted[next]?.let { promote(next, it) }
            release(previous)
        }
        return true
    }

    /**
     * The notification [id] no longer keeps the service in the foreground: the placeholder goes,
     * a game's final score is posted again so it can be dismissed.
     */
    private fun release(id: String?) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        when (id) {
            null -> Unit
            PLACEHOLDER -> manager.cancel(id.hashCode())
            else -> LiveGames.posted[id]?.let { manager.notify(id.hashCode(), it) }
        }
    }

    /** No followed game is live: leave the final scores, and let WorkManager find the next game. */
    private fun finish() {
        LiveWake.stop(this)
        stopForeground(STOP_FOREGROUND_DETACH)
        release(foreground)
        foreground = null
        LiveGames.schedule(this, LiveSchedule.STARTING_INTERVAL_MS)
        stopSelf()
    }

    companion object {
        private const val TAG = "LiveService"
        private const val PLACEHOLDER = "live-placeholder"

        /** Whether the service is watching, in this process. */
        @Volatile
        var running = false
            private set

        private val pokes = Channel<Unit>(Channel.CONFLATED)

        /** Check now (the phone woke, or a setting changed). */
        fun poke() {
            pokes.trySend(Unit)
        }

        /**
         * Starts the watch. False when Android won't let it start from here (the app is in the
         * background and its battery use isn't Unrestricted): WorkManager watches instead.
         */
        fun start(context: Context): Boolean =
            try {
                context.startForegroundService(Intent(context, LiveService::class.java))
                true
            } catch (e: ForegroundServiceStartNotAllowedException) {
                Log.i(TAG, "Not allowed to start from the background", e)
                false
            } catch (e: IllegalStateException) {
                Log.w(TAG, "Couldn't start", e)
                false
            }
    }
}
