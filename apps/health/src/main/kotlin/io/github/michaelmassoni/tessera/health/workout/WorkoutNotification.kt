package io.github.michaelmassoni.tessera.health.workout

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.Icon
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.graphics.createBitmap
import io.github.michaelmassoni.tessera.health.MainActivity
import io.github.michaelmassoni.tessera.health.R
import io.github.michaelmassoni.tessera.health.engine.ActiveWorkout
import io.github.michaelmassoni.tessera.health.engine.DistanceUnit
import io.github.michaelmassoni.tessera.health.engine.Routes
import io.github.michaelmassoni.tessera.health.engine.Units
import io.github.michaelmassoni.tessera.health.engine.WeightUnit
import io.github.michaelmassoni.tessera.health.engine.showsSpeed
import io.github.michaelmassoni.tessera.health.engine.strength.ActiveSession
import io.github.michaelmassoni.tessera.health.engine.strength.ExerciseKind
import io.github.michaelmassoni.tessera.health.engine.strength.Library
import io.github.michaelmassoni.tessera.health.engine.strength.Logging.current
import io.github.michaelmassoni.tessera.health.engine.strength.Previous
import io.github.michaelmassoni.tessera.health.engine.strength.Session
import io.github.michaelmassoni.tessera.health.engine.strength.SetType
import io.github.michaelmassoni.tessera.health.engine.strength.Weights
import io.github.michaelmassoni.tessera.health.engine.strength.WorkSet
import io.github.michaelmassoni.tessera.health.engine.tracksRoute
import io.github.michaelmassoni.tessera.health.healthStore
import io.github.michaelmassoni.tessera.health.strengthStore
import io.github.michaelmassoni.tessera.health.ui.clock
import io.github.michaelmassoni.tessera.health.ui.distanceWithUnit
import io.github.michaelmassoni.tessera.health.ui.number
import io.github.michaelmassoni.tessera.health.ui.routeDistance
import io.github.michaelmassoni.tessera.health.ui.strength.loadPhoto
import io.github.michaelmassoni.tessera.health.ui.workoutIcon
import io.github.michaelmassoni.tessera.health.ui.workoutName
import java.time.Duration
import java.time.Instant

/**
 * The live notification while a workout is in progress (docs/health.md, Live notification): the
 * strength workout's current exercise and set, or the rest's countdown; a timed workout's time. An
 * ongoing notification, not a service: the system ticks the time itself. Rests add a short
 * foreground service ([RestService]) for the alarm at the end, which shows this same notification.
 */
object WorkoutNotification {
    const val ID = 4100
    private const val ALERT_ID = 4101

    // "workout" was 1.3.0's, at default importance: a channel's importance can't change, so a new one.
    private const val OLD_CHANNEL = "workout"
    private const val CHANNEL = "workout_progress"
    private const val CHANNEL_TIMED = "timed_activity"
    private const val CHANNEL_REST = "rest_over"
    private const val ALERT_TIMEOUT_MS = 15_000L

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.deleteNotificationChannel(OLD_CHANNEL)
        manager.createNotificationChannels(
            listOf(
                // Strength: low importance, as Hevy's: in the Silent section, no sound, still on the lock screen.
                NotificationChannel(CHANNEL, context.getString(R.string.channel_workout), NotificationManager.IMPORTANCE_LOW).apply {
                    setSound(null, null)
                    enableVibration(false)
                    setShowBadge(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                },
                // A walk and the like: default importance, so it isn't among the silent ones, but no sound.
                NotificationChannel(
                    CHANNEL_TIMED,
                    context.getString(R.string.channel_timed),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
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

    private fun base(
        context: Context,
        channel: String,
    ): Notification.Builder {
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
            .Builder(context, channel)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_WORKOUT)
            // Its own group, and the rest alert another: else Android bundles the two.
            .setGroup(channel)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(open)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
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
        val builder = base(context, CHANNEL).setSmallIcon(R.drawable.ic_fitness_center)
        val now = System.currentTimeMillis()
        val current = active.current()
        val next = current?.let { (i, j) -> describe(context, active, i, j, library, history, unit) }
        next?.third?.let { builder.setLargeIcon(Icon.createWithBitmap(it)) }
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
                .setShowWhen(false)
            if (current != null) {
                builder.addAction(
                    action(
                        context,
                        R.string.notification_complete_set,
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

    /** The exercise's name, "Set 2/4 · 50 kg × 12 reps" and its photo (round), for set [set] of exercise [index]. */
    private fun describe(
        context: Context,
        active: ActiveSession,
        index: Int,
        set: Int,
        library: Library,
        history: List<Session>,
        unit: WeightUnit,
    ): Triple<String, String, Bitmap?> {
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
        val photo = if (exercise.image) loadPhoto(context, exercise.id)?.let(::round) else null
        return Triple(exercise.name, listOfNotNull(position, type, values).joinToString(" · "), photo)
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
            kind.weight && weight != null && set.reps != null -> {
                context.resources.getQuantityString(
                    R.plurals.notification_weight_reps,
                    set.reps,
                    weight,
                    set.reps,
                )
            }

            kind.reps && set.reps != null -> {
                context.resources.getQuantityString(R.plurals.reps_value, set.reps, set.reps)
            }

            kind.time && set.seconds != null -> {
                clock(set.seconds * 1000L)
            }

            else -> {
                null
            }
        }
    }

    /**
     * A walk, yoga and the rest: a Live Update (docs/health.md, Live notification), with the time in
     * the status bar chip. Android 17 lays out the time, distance and pace as metrics.
     */
    private fun timedNotification(
        context: Context,
        workout: ActiveWorkout,
    ): Notification {
        val now = System.currentTimeMillis()
        val elapsed = workout.elapsed(now)
        val covered = covered(context, workout)
        val distance = covered?.let { (metres, unit) -> distanceWithUnit(context, metres, unit) }
        val builder =
            base(context, CHANNEL_TIMED)
                .setSmallIcon(workoutIcon(workout.type))
                .setContentTitle(workoutName(context, workout.type))
        if (workout.paused) {
            val paused = context.getString(R.string.notification_paused, clock(elapsed))
            builder
                .setContentText(
                    if (distance == null) paused else context.getString(R.string.notification_paused_distance, paused, distance),
                ).setShowWhen(false)
                .addAction(action(context, R.string.resume, WorkoutReceiver.intent(context, WorkoutReceiver.RESUME)))
        } else {
            builder
                .setWhen(now - elapsed)
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setContentText(distance)
                .addAction(action(context, R.string.pause, WorkoutReceiver.intent(context, WorkoutReceiver.PAUSE)))
        }
        if (Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1) {
            builder.setRequestPromotedOngoing(true)
            if (workout.paused) builder.setShortCriticalText(context.getString(R.string.paused))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
            // The time is the first metric, in the card and the chip: not beside the title too.
            builder.setStyle(metrics(context, workout, now, covered)).setShowWhen(false).setUsesChronometer(false)
        }
        return builder.build()
    }

    /** The time, which the system ticks, then the distance and pace (speed on a ride) when outdoors. */
    @RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
    private fun metrics(
        context: Context,
        workout: ActiveWorkout,
        now: Long,
        covered: Pair<Double, DistanceUnit>?,
    ): Notification.MetricStyle {
        val elapsed = workout.elapsed(now)
        val format = Notification.Metric.TimeDifference.FORMAT_CHRONOMETER
        val time =
            if (workout.paused) {
                Notification.Metric.TimeDifference.forPausedStopwatch(Duration.ofMillis(elapsed), format)
            } else {
                Notification.Metric.TimeDifference.forStopwatch(Instant.ofEpochMilli(now - elapsed), format)
            }
        val style = Notification.MetricStyle().addMetric(Notification.Metric(time, context.getString(R.string.route_duration)))
        val (metres, unit) = covered ?: return style

        fun add(
            value: String?,
            valueUnit: Int,
            label: Int,
        ) {
            val text =
                if (value == null) {
                    Notification.Metric.FixedText(context.getString(R.string.route_no_value))
                } else {
                    Notification.Metric.FixedText(value, context.getString(valueUnit))
                }
            style.addMetric(Notification.Metric(text, context.getString(label)))
        }
        val miles = unit == DistanceUnit.Miles
        add(
            routeDistance(metres, unit),
            if (miles) R.string.notification_unit_mi else R.string.notification_unit_km,
            R.string.notification_distance,
        )
        if (workout.type.showsSpeed) {
            add(
                Routes.speed(metres, elapsed, unit)?.let { number(it, 1) },
                if (miles) R.string.notification_unit_mph else R.string.notification_unit_kmh,
                R.string.notification_speed,
            )
        } else {
            add(
                Routes.pace(metres, elapsed, unit)?.let { clock(it * 1000) },
                if (miles) R.string.notification_unit_per_mi else R.string.notification_unit_per_km,
                R.string.notification_pace,
            )
        }
        return style
    }

    /** Metres so far on a walk, run, ride or hike and the user's unit, or null for other workouts. */
    private fun covered(
        context: Context,
        workout: ActiveWorkout,
    ): Pair<Double, DistanceUnit>? {
        if (!workout.type.tracksRoute) return null
        val route = RouteRecorder.load(context, workout.start)
        val metres = Routes.distance(Routes.segments(route.points, workout.pauses))
        val country =
            context.resources.configuration.locales[0]
                .country
        val units =
            context.healthStore
                .current()
                .prefs.units ?: Units.forCountry(country)
        return metres to units.distance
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
                .apply { next?.third?.let { setLargeIcon(Icon.createWithBitmap(it)) } }
                .setContentIntent(open)
                .build(),
        )
    }

    /** [bitmap] cropped to a circle, as Hevy shows the exercise. */
    private fun round(bitmap: Bitmap): Bitmap {
        val size = minOf(bitmap.width, bitmap.height)
        val out = createBitmap(size, size)
        val paint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader =
                    BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                        setLocalMatrix(Matrix().apply { setTranslate(-(bitmap.width - size) / 2f, -(bitmap.height - size) / 2f) })
                    }
            }
        Canvas(out).drawCircle(size / 2f, size / 2f, size / 2f, paint)
        return out
    }
}
