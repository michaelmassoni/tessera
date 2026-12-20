package io.github.michaelmassoni.tessera.health.workout

import android.Manifest
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.os.IBinder
import io.github.michaelmassoni.tessera.health.engine.RoutePoint
import io.github.michaelmassoni.tessera.health.engine.tracksRoute
import io.github.michaelmassoni.tessera.health.healthStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Records a walk, run, ride or hike's route (docs/health.md, Routes): a location foreground service
 * from Start to Finish or Discard, so GPS carries on with the screen off. It shows the live workout
 * notification, with the distance. Fixes come from the GPS itself through [LocationManager], not
 * Play Services.
 */
class TrackService :
    Service(),
    LocationListener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var workoutStart: Long? = null
    private var lastNotified = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        val workout = healthStore.current().workout
        val notification = WorkoutNotification.build(this)
        if (workout == null || !workout.type.tracksRoute || notification == null || !permitted(this)) {
            stop()
            return START_NOT_STICKY
        }
        // Refused when started from the background (after the system ended the process); the app
        // starts it again when opened.
        val started = runCatching { startForeground(WorkoutNotification.ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION) }
        if (started.isFailure) {
            stop()
            return START_NOT_STICKY
        }
        if (workoutStart == null) {
            workoutStart = workout.start
            scope.launch(Dispatchers.IO) { RouteRecorder.load(this@TrackService, workout.start) }
            listen()
            scope.launch { watch() }
        }
        return START_STICKY
    }

    @Suppress("MissingPermission") // Checked in onStartCommand.
    private fun listen() {
        val manager = getSystemService(LocationManager::class.java)
        val request =
            LocationRequest
                .Builder(INTERVAL_MS)
                .setQuality(LocationRequest.QUALITY_HIGH_ACCURACY)
                .setMinUpdateIntervalMillis(INTERVAL_MS)
                .build()
        val _ = runCatching { manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, request, mainExecutor, this) }
    }

    /** Stops when the workout ends, and keeps the notification's paused state up to date. */
    private suspend fun watch() {
        healthStore.data
            .map { it?.workout }
            .distinctUntilChanged()
            .collectLatest { workout ->
                if (workout == null || workout.start != workoutStart) {
                    stop()
                } else {
                    notifyNow()
                }
            }
    }

    override fun onLocationChanged(location: Location) {
        val start = workoutStart ?: return
        val workout = healthStore.current().workout ?: return
        val fix =
            RoutePoint(
                time = location.time,
                latitude = location.latitude,
                longitude = location.longitude,
                accuracy = if (location.hasAccuracy()) location.accuracy else null,
                altitude = if (location.hasAltitude()) location.altitude else null,
            )
        scope.launch(Dispatchers.IO) {
            RouteRecorder.add(this@TrackService, start, fix, recording = !workout.paused)
            // The distance in the notification, every few seconds rather than every fix.
            if (System.currentTimeMillis() - lastNotified >= NOTIFY_MS) notifyNow()
        }
    }

    private fun notifyNow() {
        lastNotified = System.currentTimeMillis()
        scope.launch(Dispatchers.IO) { WorkoutNotification.update(this@TrackService) }
    }

    override fun onProviderDisabled(provider: String) = notifyNow()

    override fun onProviderEnabled(provider: String) = notifyNow()

    private fun stop() {
        getSystemService(LocationManager::class.java).removeUpdates(this)
        stopForeground(STOP_FOREGROUND_DETACH)
        stopSelf()
        scope.launch(Dispatchers.IO) { WorkoutNotification.update(applicationContext) }
    }

    override fun onDestroy() {
        getSystemService(LocationManager::class.java).removeUpdates(this)
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val INTERVAL_MS = 1_000L
        private const val NOTIFY_MS = 5_000L

        fun permitted(context: Context): Boolean =
            context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

        /** Starts recording if an outdoor workout is running and location is allowed. From the app, in the foreground. */
        fun startIfTracking(context: Context) {
            val workout = context.healthStore.current().workout ?: return
            if (!workout.type.tracksRoute || !permitted(context)) return
            val _ = runCatching { context.startForegroundService(Intent(context, TrackService::class.java)) }
        }
    }
}
