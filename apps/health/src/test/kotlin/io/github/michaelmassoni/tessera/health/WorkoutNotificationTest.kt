package io.github.michaelmassoni.tessera.health

import android.app.Notification
import android.app.NotificationManager
import io.github.michaelmassoni.tessera.health.engine.ActiveWorkout
import io.github.michaelmassoni.tessera.health.engine.DistanceUnit
import io.github.michaelmassoni.tessera.health.engine.Units
import io.github.michaelmassoni.tessera.health.engine.WorkoutType
import io.github.michaelmassoni.tessera.health.engine.strength.ActiveSession
import io.github.michaelmassoni.tessera.health.workout.WorkoutNotification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Which workouts ask to be a Live Update, and what theirs shows (docs/health.md, Live notification). */
@RunWith(RobolectricTestRunner::class)
class WorkoutNotificationTest {
    private val app = RuntimeEnvironment.getApplication() as HealthApplication
    private val started = System.currentTimeMillis() - 60_000

    private fun timed(workout: ActiveWorkout): Notification {
        app.store.update { it.copy(workout = workout, prefs = it.prefs.copy(units = Units(distance = DistanceUnit.Kilometres))) }
        return WorkoutNotification.build(app)!!
    }

    private fun metrics(notification: Notification) =
        (Notification.Builder.recoverBuilder(app, notification).style as Notification.MetricStyle).metrics

    private fun importance(notification: Notification) =
        app.getSystemService(NotificationManager::class.java).getNotificationChannel(notification.channelId).importance

    @Test fun `a walk is a Live Update with its time, distance and pace`() {
        val walk = timed(ActiveWorkout(WorkoutType.Walk, started))
        assertTrue(walk.hasPromotableCharacteristics())
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, importance(walk))
        assertEquals(listOf("Duration", "Distance", "Pace"), metrics(walk).map { it.label })
    }

    @Test fun `a ride shows speed, and yoga only the time`() {
        assertEquals(listOf("Duration", "Distance", "Speed"), metrics(timed(ActiveWorkout(WorkoutType.Cycle, started))).map { it.label })
        assertEquals(listOf("Duration"), metrics(timed(ActiveWorkout(WorkoutType.Yoga, started))).map { it.label })
    }

    @Test fun `paused, it stays a Live Update with the time stopped`() {
        val paused = timed(ActiveWorkout(WorkoutType.Walk, started).pause(started + 30_000))
        assertTrue(paused.hasPromotableCharacteristics())
        assertEquals("Paused", paused.shortCriticalText)
        val time = metrics(paused).first().value as Notification.Metric.TimeDifference
        assertEquals(30_000L, time.pausedDuration!!.toMillis())
    }

    @Test fun `a strength workout stays quiet`() {
        app.strength.update { it.copy(active = ActiveSession(id = "s", title = "Push", start = started)) }
        val strength = WorkoutNotification.build(app)!!
        assertFalse(strength.hasPromotableCharacteristics())
        assertEquals(NotificationManager.IMPORTANCE_LOW, importance(strength))
    }
}
