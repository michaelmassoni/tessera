package io.github.michaelmassoni.tessera.journal.reminders

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import io.github.michaelmassoni.tessera.journal.JournalSettings
import io.github.michaelmassoni.tessera.journal.MainActivity
import io.github.michaelmassoni.tessera.journal.R
import io.github.michaelmassoni.tessera.journal.engine.Questions
import io.github.michaelmassoni.tessera.journal.engine.Reminder
import io.github.michaelmassoni.tessera.journal.journal
import java.time.LocalDate
import java.time.ZonedDateTime
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** The daily reminder (docs/journal.md, Reminder): one inexact alarm, set again each time it goes off. */
object DailyReminder {
    private const val CHANNEL = "reminder"
    private const val ID = 1

    /** Sets the next alarm, or clears it when the reminder is off. Setting it twice is harmless. */
    fun schedule(context: Context) {
        val settings = JournalSettings(context)
        val alarms = context.getSystemService(AlarmManager::class.java)
        val alarm =
            PendingIntent.getBroadcast(
                context,
                0,
                Intent(context, ReminderReceiver::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        if (settings.reminder) {
            val next = Reminder.next(ZonedDateTime.now(), settings.reminderTime)
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.toInstant().toEpochMilli(), alarm)
        } else {
            alarms.cancel(alarm)
        }
    }

    /** Shows it, unless today is written already. It never shows anything from the journal. */
    fun show(context: Context) {
        val settings = JournalSettings(context)
        val today = LocalDate.now()
        if (!settings.reminder || context.journal.store.hasPage(today)) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.channel_reminder), NotificationManager.IMPORTANCE_DEFAULT),
        )
        val questions = context.resources.getStringArray(R.array.questions)
        val open =
            PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_TODAY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val notification =
            NotificationCompat
                .Builder(context, CHANNEL)
                .setSmallIcon(DesignR.drawable.ic_edit)
                .setContentTitle(context.getString(R.string.reminder_title))
                .setContentText(if (settings.questions) questions[Questions.index(today, 0, questions.size)] else null)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
        try {
            NotificationManagerCompat.from(context).notify(ID, notification)
        } catch (_: SecurityException) {
            // Notifications are turned off for the app.
        }
    }

    fun clear(context: Context) = NotificationManagerCompat.from(context).cancel(ID)
}

/** The alarm. Only this app sends it. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        DailyReminder.show(context)
        DailyReminder.schedule(context)
    }
}

/** After a restart, an app update or a change of time or time zone: set the alarm again. */
class RestartReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action in ACTIONS) DailyReminder.schedule(context)
    }

    private companion object {
        val ACTIONS =
            setOf(
                Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_MY_PACKAGE_REPLACED,
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED,
            )
    }
}
