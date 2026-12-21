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
import io.github.michaelmassoni.tessera.health.MainActivity
import io.github.michaelmassoni.tessera.health.R
import io.github.michaelmassoni.tessera.health.engine.Recaps
import io.github.michaelmassoni.tessera.health.healthStore
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/**
 * The weekly summary's notification (docs/health.md, Weekly summary): Monday at 9, for the week just
 * ended, opening its page. An inexact alarm is enough; it sets the next one each time it rings.
 */
object WeeklySummary {
    private const val CHANNEL = "recap"
    private const val NOTIFICATION = 7_001

    /** Sets next Monday's alarm, or clears it when the summary is turned off. */
    fun schedule(context: Context) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val pending =
            PendingIntent.getBroadcast(
                context,
                NOTIFICATION,
                Intent(context, WeeklySummaryReceiver::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        if (!context.healthStore
                .current()
                .prefs.weeklySummary
        ) {
            alarms.cancel(pending)
            return
        }
        val zone = ZoneId.systemDefault()
        val at = Recaps.nextSend(LocalDateTime.now(zone))
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.atZone(zone).toInstant().toEpochMilli(), pending)
    }

    fun notify(context: Context) {
        if (!context.healthStore
                .current()
                .prefs.weeklySummary
        ) {
            return
        }
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.channel_recap), NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = context.getString(R.string.channel_recap_description)
                },
            )
        }
        val monday = Recaps.lastWeek(LocalDate.now())
        val format = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
        val week = context.getString(R.string.workout_times, monday.format(format), monday.plusDays(6).format(format))
        val open =
            PendingIntent.getActivity(
                context,
                NOTIFICATION,
                Intent(context, MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_RECAP, monday.toEpochDay())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val notification =
            NotificationCompat
                .Builder(context, CHANNEL)
                .setSmallIcon(DesignR.drawable.ic_view_week)
                .setContentTitle(context.getString(R.string.recap_notification_title))
                .setContentText(context.getString(R.string.recap_card_text, week))
                .setContentIntent(open)
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
                .build()
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION, notification)
        } catch (_: SecurityException) {
            // Notifications were turned off between the check and now: nothing to show.
        }
    }
}

/** Monday's alarm: the notification, then next week's alarm. */
class WeeklySummaryReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val pending = goAsync()
        Thread {
            try {
                WeeklySummary.notify(context)
                WeeklySummary.schedule(context)
            } finally {
                pending.finish()
            }
        }.start()
    }
}
