package io.github.michaelmassoni.tessera.journal.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.DateFormat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import io.github.michaelmassoni.tessera.journal.JournalSettings
import io.github.michaelmassoni.tessera.journal.MainActivity
import io.github.michaelmassoni.tessera.journal.R
import io.github.michaelmassoni.tessera.journal.engine.Mood
import io.github.michaelmassoni.tessera.journal.engine.Questions
import io.github.michaelmassoni.tessera.journal.engine.Reminder
import io.github.michaelmassoni.tessera.journal.engine.Streak
import io.github.michaelmassoni.tessera.journal.journal
import io.github.michaelmassoni.tessera.journal.ui.label
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.Calendar
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** The daily reminder (docs/journal.md, Reminder): one inexact alarm, set again each time it goes off. */
object DailyReminder {
    private const val CHANNEL = "reminder"
    private const val ID = 1
    private const val SAVED_MS = 20_000L

    /** A notification has room for three buttons. */
    private val MOODS = listOf(Mood.Good, Mood.Okay, Mood.Bad)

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
        val streak = if (settings.streaks) Streak.of(context.journal.store.written(), today).current else 0
        val questions = context.resources.getStringArray(R.array.questions)
        val question = if (settings.questions) questions[Questions.index(today, 0, questions.size)] else null
        val notification =
            builder(context)
                .setContentTitle(
                    if (streak > 1) {
                        context.resources.getQuantityString(R.plurals.reminder_streak, streak, streak)
                    } else {
                        context.getString(R.string.reminder_title)
                    },
                ).setContentText(question)
                .setStyle(
                    NotificationCompat.BigTextStyle().bigText(
                        listOfNotNull(question, context.getString(R.string.reminder_mood)).joinToString("\n\n"),
                    ),
                ).setCategory(NotificationCompat.CATEGORY_REMINDER)
        MOODS.forEach { notification.addAction(moodAction(context, today, it)) }
        post(context, notification)
    }

    /** After a mood was chosen in the reminder: what it did, for a moment. */
    fun showSaved(
        context: Context,
        saved: Boolean,
    ) {
        val streak = if (JournalSettings(context).streaks) Streak.of(context.journal.store.written(), LocalDate.now()).current else 0
        val title =
            when {
                !saved -> context.getString(R.string.save_failed)
                streak > 1 -> context.resources.getQuantityString(R.plurals.streak_days, streak, streak)
                else -> context.getString(R.string.reminder_saved)
            }
        post(
            context,
            builder(context)
                .setContentTitle(title)
                .setContentText(if (saved) context.getString(R.string.reminder_add) else null)
                .setSilent(true)
                .setTimeoutAfter(SAVED_MS),
        )
    }

    /** What both have in common. Tapping either opens today. */
    private fun builder(context: Context): NotificationCompat.Builder {
        val open =
            PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_TODAY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        return NotificationCompat
            .Builder(context, CHANNEL)
            .setSmallIcon(DesignR.drawable.ic_edit)
            .setContentIntent(open)
            .setAutoCancel(true)
    }

    private fun moodAction(
        context: Context,
        date: LocalDate,
        mood: Mood,
    ): NotificationCompat.Action {
        val choose =
            PendingIntent.getBroadcast(
                context,
                mood.value,
                Intent(context, MoodReceiver::class.java)
                    .putExtra(MoodReceiver.DATE, date.toString())
                    .putExtra(MoodReceiver.MOOD, mood.value),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        return NotificationCompat.Action
            .Builder(null, context.getString(mood.label), choose)
            // Nobody else writes in it from the lock screen.
            .setAuthenticationRequired(true)
            .build()
    }

    private fun post(
        context: Context,
        notification: NotificationCompat.Builder,
    ) {
        try {
            NotificationManagerCompat.from(context).notify(ID, notification.build())
        } catch (_: SecurityException) {
            // Notifications are turned off for the app.
        }
    }

    /** Whether notifications can be shown without asking first. */
    fun allowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** [time] as the phone shows times (12 or 24 hours). */
    fun clock(
        context: Context,
        time: LocalTime,
    ): String {
        val at =
            Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, time.hour)
                set(Calendar.MINUTE, time.minute)
            }
        return DateFormat.getTimeFormat(context).format(at.time)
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

/** A mood chosen in the reminder, for the day it was about, even after midnight. Only this app sends it. */
class MoodReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val date = intent.getStringExtra(DATE)?.let(LocalDate::parse) ?: return
        val mood = Mood.of(intent.getIntExtra(MOOD, 0)) ?: return
        val app = context.journal
        val pending = goAsync()
        app.scope.launch(app.writes) {
            try {
                // One chosen in the app since then stays.
                val saved = app.store.update(date) { it.copy(mood = it.mood ?: mood) }
                DailyReminder.showSaved(app, saved)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val DATE = "date"
        const val MOOD = "mood"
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
