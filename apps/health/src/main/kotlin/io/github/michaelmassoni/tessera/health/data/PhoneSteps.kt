package io.github.michaelmassoni.tessera.health.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.michaelmassoni.tessera.health.engine.StepCounter
import io.github.michaelmassoni.tessera.health.healthStore
import io.github.michaelmassoni.tessera.health.widget.HealthWidget
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * Counting steps with the phone's own sensor (docs/health.md, Steps from the phone): the step
 * counter keeps counting at low power, and every 15 minutes (and at boot) the steps since the last
 * read are written to Health Connect.
 */
object PhoneSteps {
    private const val WORK = "phone-steps"
    private const val NOW = "phone-steps-now"

    fun hasSensor(context: Context): Boolean =
        context.getSystemService(SensorManager::class.java)?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) != null

    fun permitted(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED

    /** Starts or stops the periodic read to match the setting; reads once now when on. */
    fun sync(context: Context) {
        val work = WorkManager.getInstance(context)
        val on =
            context.healthStore
                .current()
                .prefs.countSteps == true && hasSensor(context) && permitted(context)
        if (on) {
            work.enqueueUniquePeriodicWork(
                WORK,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<StepWorker>(15, TimeUnit.MINUTES).build(),
            )
            work.enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<StepWorker>().build())
        } else {
            work.cancelUniqueWork(WORK)
        }
    }

    /** The counter's current value, or null if it doesn't answer within a few seconds. */
    suspend fun readCounter(context: Context): Long? {
        val sensors = context.getSystemService(SensorManager::class.java) ?: return null
        val sensor = sensors.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) ?: return null
        return withTimeoutOrNull(10_000) {
            suspendCancellableCoroutine { cont ->
                val listener =
                    object : SensorEventListener {
                        override fun onSensorChanged(event: SensorEvent) {
                            sensors.unregisterListener(this)
                            if (cont.isActive) cont.resume(event.values[0].toLong())
                        }

                        override fun onAccuracyChanged(
                            sensor: Sensor,
                            accuracy: Int,
                        ) = Unit
                    }
                sensors.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL)
                cont.invokeOnCancellation { sensors.unregisterListener(listener) }
            }
        }
    }

    /** Reads the counter and writes the steps since the last read. */
    suspend fun record(context: Context) {
        if (!permitted(context)) return
        val counter = readCounter(context) ?: return
        val now = System.currentTimeMillis()
        val bootAt = now - SystemClock.elapsedRealtime()
        val store = context.healthStore
        val (state, interval) = StepCounter.next(store.stepState(), counter, now, bootAt)
        // Only move the starting point on once the steps are safely written.
        if (interval == null || Connect(context).writeSteps(interval)) store.saveStepState(state)
    }
}

class StepWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        PhoneSteps.record(applicationContext)
        // The widget reads the new total (when Health may read in the background).
        HealthWidget.refresh(applicationContext)
        return Result.success()
    }
}
