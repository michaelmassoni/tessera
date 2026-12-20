package io.github.michaelmassoni.tessera.health.workout

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import io.github.michaelmassoni.tessera.health.engine.strength.Logging.skipRest
import io.github.michaelmassoni.tessera.health.strengthStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Lives only during a rest (docs/health.md, rest timer): a short foreground service, so the end of
 * the rest sounds on time with the screen off, without the exact-alarm permission. It shows the live
 * notification, and goes when the rest ends, is skipped or the workout does.
 */
class RestService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watching: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        val notification = WorkoutNotification.build(this)
        if (notification == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(WorkoutNotification.ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE)
        } else {
            startForeground(WorkoutNotification.ID, notification)
        }
        if (watching == null) watching = scope.launch { watch() }
        return START_NOT_STICKY
    }

    private suspend fun watch() {
        val store = strengthStore
        store.data.map { it?.active?.restUntil }.distinctUntilChanged().collectLatest { until ->
            val now = System.currentTimeMillis()
            if (until == null || until <= now) {
                end()
                return@collectLatest
            }
            withContext(Dispatchers.IO) { WorkoutNotification.update(this@RestService) }
            delay(until - now)
            if (store.current().active?.restUntil == until) {
                WorkoutNotification.restOver(this@RestService)
                store.update { d -> if (d.active?.restUntil == until) d.copy(active = d.active.skipRest()) else d }
            }
        }
    }

    private fun end() {
        stopForeground(STOP_FOREGROUND_DETACH)
        stopSelf()
        scope.launch(Dispatchers.IO) { WorkoutNotification.update(applicationContext) }
    }

    @Deprecated("Android 14 only; Android 15 calls the one with the service type")
    override fun onTimeout(startId: Int) = end()

    /** Android 14+: a short service's three minutes are up; a longer rest goes on without the alarm. */
    override fun onTimeout(
        startId: Int,
        fgsType: Int,
    ) = end()

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        /** Starts the service if a rest is running. Allowed from the app or a notification's button. */
        fun startIfResting(context: Context) {
            val until =
                context.strengthStore
                    .current()
                    .active
                    ?.restUntil ?: return
            if (until <= System.currentTimeMillis()) return
            val _ = runCatching { context.startForegroundService(Intent(context, RestService::class.java)) }
        }
    }
}
