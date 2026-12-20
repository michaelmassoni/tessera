package io.github.michaelmassoni.tessera.health.workout

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import io.github.michaelmassoni.tessera.health.MainActivity
import io.github.michaelmassoni.tessera.health.R
import io.github.michaelmassoni.tessera.health.engine.ActiveWorkout
import io.github.michaelmassoni.tessera.health.engine.WeightUnit
import io.github.michaelmassoni.tessera.health.engine.strength.ActiveSession
import io.github.michaelmassoni.tessera.health.engine.strength.ExerciseKind
import io.github.michaelmassoni.tessera.health.engine.strength.Library
import io.github.michaelmassoni.tessera.health.engine.strength.Logging.current
import io.github.michaelmassoni.tessera.health.engine.strength.Previous
import io.github.michaelmassoni.tessera.health.engine.strength.Session
import io.github.michaelmassoni.tessera.health.engine.strength.SetType
import io.github.michaelmassoni.tessera.health.engine.strength.Weights
import io.github.michaelmassoni.tessera.health.engine.strength.WorkSet
import io.github.michaelmassoni.tessera.health.healthStore
import io.github.michaelmassoni.tessera.health.strengthStore
import io.github.michaelmassoni.tessera.health.ui.clock
import io.github.michaelmassoni.tessera.health.ui.workoutIcon
import io.github.michaelmassoni.tessera.health.ui.workoutName

/**
 * The live notification while a workout is in progress (docs/health.md, Live notification): the
 * strength workout's current exercise and set, or the rest's countdown; a timed workout's time. An
 * ongoing notification, not a service: the system ticks the time itself. Rests add a short
 * foreground service ([RestService]) for the alarm at the end, which shows this same notification.
 */
object WorkoutNotification {
    const val ID = 4100
    private const val ALERT_ID = 4101
    private const val CHANNEL = "workout"
    private const val CHANNEL_REST = "rest_over"
    private const val ALERT_TIMEOUT_MS = 15_000L

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannels(
            listOf(
                // Default importance so it shows on the lock screen, but silent: it changes often.
                NotificationChannel(CHANNEL, context.getString(R.string.channel_workout), NotificationManager.IMPORTANCE_DEFAULT).apply {
                    setSound(null, null)
                    enableVibration(false)
                    setShowBadge(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                },
                // The end of a rest: sound and vibration, as Hevy's.
                NotificationChannel(CHANNEL_REST, context.getString(R.string.channel_rest), NotificationManager.IMPORTANCE_HIGH).apply {
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                },
            ),
        )
    }

    /** Posts, changes or removes the notification to match what's in progress. Blocking: off the main thread. */
    fun update(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val notification = build(context)
        if (notification == null) {
            manager.cancel(ID)
        } else if (manager.areNotificationsEnabled()) {
            manager.notify(ID, notification)
        }
    }

    /** The notification for what's in progress, or null when nothing is. */
    fun build(context: Context): Notification? {
        val strength = context.strengthStore
        val data = strength.current()
        val active = data.active
        if (active != null) return strengthNotification(context, active, strength.library(data), data.sessions, data.settings.unit)
        val timed = context.healthStore.current().workout ?: return null
        return timedNotification(context, timed)
    }

    private fun base(context: Context): Notification.Builder {
        ensureChannels(context)
        val open =
            PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_OPEN_WORKOUT, true)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        return Notification
            .Builder(context, CHANNEL)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_WORKOUT)
            // Its own group, and the rest alert another: else Android bundles the two.
            .setGroup(CHANNEL)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(open)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .live()
    }

    /** Android 16 QPR1+: asks for a Live Update (status bar chip, top of the lock screen); the system decides. */
    private fun Notification.Builder.live(): Notification.Builder {
        if (Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1) setRequestPromotedOngoing(true)
        return this
    }

    private fun action(
        context: Context,
        label: Int,
        intent: Intent,
    ): Notification.Action =
        Notification.Action
            .Builder(
                null,
                context.getString(label),
                PendingIntent.getBroadcast(
                    context,
                    intent.action.hashCode(),
                    intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            ).build()

    private fun strengthNotification(
        context: Context,
        active: ActiveSession,
        library: Library,
        history: List<Session>,
        unit: WeightUnit,
    ): Notification {
        val builder = base(context).setSmallIcon(R.drawable.ic_fitness_center).setSubText(active.title)
        val now = System.currentTimeMillis()
        val current = active.current()
        val next = current?.let { (i, j) -> describe(context, active, i, j, library, history, unit) }
        val resting = (active.restUntil ?: 0) > now
        if (resting) {
            builder
                .setContentTitle(context.getString(R.string.notification_rest))
                .setContentText(next?.let { context.getString(R.string.notification_next, it.first, it.second) })
                .setWhen(active.restUntil!!)
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .addAction(action(context, R.string.rest_plus, WorkoutReceiver.intent(context, WorkoutReceiver.ADD_REST)))
                .addAction(action(context, R.string.skip_rest, WorkoutReceiver.intent(context, WorkoutReceiver.SKIP_REST)))
        } else {
            builder
                .setContentTitle(next?.first ?: context.getString(R.string.notification_all_done))
                .setContentText(next?.second ?: context.getString(R.string.notification_finish))
                .setWhen(active.start)
                .setShowWhen(true)
                .setUsesChronometer(true)
            if (current != null) {
                builder.addAction(
                    action(
                        context,
                        R.string.notification_done,
                        WorkoutReceiver
                            .intent(
                                context,
                                WorkoutReceiver.TICK,
                            ).putExtra(WorkoutReceiver.EXTRA_EXERCISE, current.first)
                            .putExtra(WorkoutReceiver.EXTRA_SET, current.second),
                    ),
                )
            }
        }
        return builder.build()
    }

    /** The exercise's name and "Set 2 of 4 · 50 kg × 12" for set [set] of exercise [index]. */
    private fun describe(
        context: Context,
        active: ActiveSession,
        index: Int,
        set: Int,
        library: Library,
        history: List<Session>,
        unit: WeightUnit,
    ): Pair<String, String> {
        val entry = active.exercises[index]
        val exercise = library.of(entry.exerciseId)
        val hint = entry.sets[set].orHint(Previous.hints(Previous.sets(history, entry.exerciseId), entry).getOrNull(set))
        val position = context.getString(R.string.notification_set, set + 1, entry.sets.size)
        val type =
            when (entry.sets[set].type) {
                SetType.Warmup -> context.getString(R.string.set_warmup)
                SetType.Drop -> context.getString(R.string.set_drop)
                SetType.Failure -> context.getString(R.string.set_failure)
                SetType.Normal -> null
            }
        val values = values(context, hint, exercise.kind, unit)
        return exercise.name to listOfNotNull(position, type, values).joinToString(" · ")
    }

    private fun values(
        context: Context,
        set: WorkSet,
        kind: ExerciseKind,
        unit: WeightUnit,
    ): String? {
        val weight =
            set.kg?.let {
                context.getString(
                    R.string.weight_value,
                    Weights.text(it, unit),
                    context.getString(
                        if (unit ==
                            WeightUnit.Pounds
                        ) {
                            R.string.unit_lb
                        } else {
                            R.string.unit_kg
                        },
                    ),
                )
            }
        return when {
            kind.weight && weight != null && set.reps != null -> context.getString(R.string.set_weight_reps, weight, set.reps)
            kind.reps && set.reps != null -> context.getString(R.string.set_reps, set.reps)
            kind.time && set.seconds != null -> clock(set.seconds * 1000L)
            else -> null
        }
    }

    private fun timedNotification(
        context: Context,
        workout: ActiveWorkout,
    ): Notification {
        val now = System.currentTimeMillis()
        val builder =
            base(context)
                .setSmallIcon(workoutIcon(workout.type))
                .setContentTitle(workoutName(context, workout.type))
        if (workout.paused) {
            builder
                .setContentText(context.getString(R.string.notification_paused, clock(workout.elapsed(now))))
                .setShowWhen(false)
                .addAction(action(context, R.string.resume, WorkoutReceiver.intent(context, WorkoutReceiver.RESUME)))
        } else {
            builder
                .setWhen(now - workout.elapsed(now))
                .setShowWhen(true)
                .setUsesChronometer(true)
                .addAction(action(context, R.string.pause, WorkoutReceiver.intent(context, WorkoutReceiver.PAUSE)))
        }
        return builder.build()
    }

    /** The end of a rest: the next set, with the notification sound and vibration. */
    fun restOver(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        ensureChannels(context)
        val data = context.strengthStore.current()
        val active = data.active
        val next =
            active?.current()?.let { (i, j) ->
                describe(context, active, i, j, context.strengthStore.library(data), data.sessions, data.settings.unit)
            }
        val open =
            PendingIntent.getActivity(
                context,
                1,
                Intent(
                    context,
                    MainActivity::class.java,
                ).putExtra(MainActivity.EXTRA_OPEN_WORKOUT, true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        manager.notify(
            ALERT_ID,
            Notification
                .Builder(context, CHANNEL_REST)
                .setSmallIcon(R.drawable.ic_fitness_center)
                .setContentTitle(context.getString(R.string.notification_rest_over))
                .setContentText(next?.let { context.getString(R.string.notification_next, it.first, it.second) })
                .setCategory(Notification.CATEGORY_REMINDER)
                .setGroup(CHANNEL_REST)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setAutoCancel(true)
                .setTimeoutAfter(ALERT_TIMEOUT_MS)
                .setContentIntent(open)
                .build(),
        )
    }
}
