package io.github.michaelmassoni.tessera.health.reminders

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import io.github.michaelmassoni.tessera.health.MainActivity
import io.github.michaelmassoni.tessera.health.R
import io.github.michaelmassoni.tessera.health.data.Connect
import io.github.michaelmassoni.tessera.health.data.Entry
import io.github.michaelmassoni.tessera.health.engine.Metric
import io.github.michaelmassoni.tessera.health.engine.Units
import io.github.michaelmassoni.tessera.health.engine.WeightReminders
import io.github.michaelmassoni.tessera.health.engine.WeightUnit
import io.github.michaelmassoni.tessera.health.healthStore
import io.github.michaelmassoni.tessera.health.ui.number
import io.github.michaelmassoni.tessera.health.ui.parseNumber
import kotlinx.coroutines.runBlocking
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/**
 * The morning reminder to log a weight (docs/health.md, Weight reminder): off until turned on, an
 * inexact alarm a day, and a Log button that takes the weight in the notification itself.
 */
object WeightReminder {
    private const val CHANNEL = "weight"
    private const val NOTIFICATION = 7_002
    private const val SAVED_MS = 5_000L

    /** Sets the next alarm, or clears it (and a reminder still showing) when it's turned off. */
    fun schedule(context: Context) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val pending =
            PendingIntent.getBroadcast(
                context,
                NOTIFICATION,
                Intent(context, WeightReceiver::class.java).setAction(WeightReceiver.ACTION_REMIND),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val prefs = context.healthStore.current().prefs
        if (!prefs.weightReminder) {
            alarms.cancel(pending)
            clear(context)
            return
        }
        val zone = ZoneId.systemDefault()
        val at = WeightReminders.next(prefs.weightReminderAt, LocalDateTime.now(zone))
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.atZone(zone).toInstant().toEpochMilli(), pending)
    }

    /** Shows the reminder, unless today already has a weight (from a scale's app, say). */
    suspend fun remind(context: Context) {
        if (!context.healthStore
                .current()
                .prefs.weightReminder
        ) {
            return
        }
        if (Connect(context).weighedToday()) return
        show(context, context.getString(R.string.weight_reminder_text), alert = true)
    }

    /** Takes the reminder away, once a weight has been logged in the app. */
    fun clear(context: Context) = NotificationManagerCompat.from(context).cancel(NOTIFICATION)

    /** Saves what was typed in the notification; if that fails, the notification stays and says why. */
    suspend fun log(
        context: Context,
        typed: String,
    ) {
        val units = units(context)
        val kilograms = WeightReminders.kilograms(parseNumber(typed), units)
        if (kilograms == null) {
            show(context, context.getString(R.string.weight_reminder_invalid, typed.trim()))
            return
        }
        val connect = Connect(context)
        if (connect.save(Entry(metric = Metric.Weight, time = Instant.now(), value = kilograms)) == null) {
            val reason = if (connect.canWrite(Metric.Weight)) R.string.weight_reminder_failed else R.string.weight_reminder_denied
            show(context, context.getString(reason))
            return
        }
        val shown = number(units.show(Metric.Weight, kilograms), units.decimals(Metric.Weight))
        saved(context, context.getString(R.string.weight_reminder_saved, shown, unit(context, units)))
    }

    private fun units(context: Context): Units =
        context.healthStore
            .current()
            .prefs.units
            ?: Units.forCountry(
                context.resources.configuration.locales[0]
                    .country,
            )

    private fun unit(
        context: Context,
        units: Units,
    ): String = context.getString(if (units.weight == WeightUnit.Kilograms) R.string.unit_kg else R.string.unit_lb)

    private fun show(
        context: Context,
        text: String,
        alert: Boolean = false,
    ) {
        val input =
            RemoteInput
                .Builder(WeightReceiver.KEY_WEIGHT)
                .setLabel(context.getString(R.string.weight_reminder_field, unit(context, units(context))))
                .build()
        // Mutable, as Android adds what was typed to it; explicit, so only Health receives it.
        val reply =
            PendingIntent.getBroadcast(
                context,
                NOTIFICATION + 1,
                Intent(context, WeightReceiver::class.java).setAction(WeightReceiver.ACTION_LOG),
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val log =
            NotificationCompat.Action
                .Builder(R.drawable.ic_scale, context.getString(R.string.log), reply)
                .addRemoteInput(input)
                // Not from a locked phone: someone else could add a weight.
                .setAuthenticationRequired(true)
                .setAllowGeneratedReplies(false)
                .build()
        post(
            context,
            builder(context)
                .setContentTitle(context.getString(R.string.weight_reminder_title))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setOnlyAlertOnce(!alert)
                .addAction(log),
        )
    }

    private fun saved(
        context: Context,
        text: String,
    ) = post(
        context,
        builder(context)
            .setContentTitle(text)
            .setOnlyAlertOnce(true)
            .setTimeoutAfter(SAVED_MS),
    )

    private fun builder(context: Context): NotificationCompat.Builder {
        val open =
            PendingIntent.getActivity(
                context,
                NOTIFICATION,
                Intent(context, MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_LOG_WEIGHT, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        return NotificationCompat
            .Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_scale)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            // A weight isn't shown on a locked phone that hides sensitive notifications.
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
    }

    private fun post(
        context: Context,
        notification: NotificationCompat.Builder,
    ) {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.channel_weight), NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = context.getString(R.string.channel_weight_description)
                },
            )
        }
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION, notification.build())
        } catch (_: SecurityException) {
            // Notifications were turned off between the check and now: nothing to show.
        }
    }
}

/** The morning's alarm, and the weight typed in the notification. */
class WeightReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val typed = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_WEIGHT)?.toString()
        val pending = goAsync()
        Thread {
            try {
                when (intent.action) {
                    ACTION_REMIND -> {
                        // First, so a slow Health Connect can't cost tomorrow's reminder.
                        WeightReminder.schedule(context)
                        runBlocking { WeightReminder.remind(context) }
                    }

                    ACTION_LOG -> {
                        runBlocking { WeightReminder.log(context, typed.orEmpty()) }
                    }
                }
            } finally {
                pending.finish()
            }
        }.start()
    }

    companion object {
        const val ACTION_REMIND = "io.github.michaelmassoni.tessera.health.WEIGHT_REMIND"
        const val ACTION_LOG = "io.github.michaelmassoni.tessera.health.WEIGHT_LOG"
        const val KEY_WEIGHT = "weight"
    }
}
