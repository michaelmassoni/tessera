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
import io.github.michaelmassoni.tessera.health.data.PhoneSteps
import io.github.michaelmassoni.tessera.health.engine.Habit
import io.github.michaelmassoni.tessera.health.engine.HabitProgress
import io.github.michaelmassoni.tessera.health.healthStore
import io.github.michaelmassoni.tessera.health.widget.HealthWidget
import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/**
 * Habit reminders (docs/health.md, Habits): an inexact alarm per habit at its reminder time, no
 * exact-alarm permission. Nothing is shown for a habit already done, or not due that day.
 */
object HabitReminders {
    const val CHANNEL = "habits"

    /** The next time [habit] reminds, in epoch ms, after [now]. */
    fun next(
        habit: Habit,
        now: LocalDateTime,
    ): LocalDateTime? {
        val minutes = habit.reminder ?: return null
        if (habit.archived) return null
        val today = now.toLocalDate().atTime(LocalTime.of(minutes / 60, minutes % 60))
        return if (today.isAfter(now)) today else today.plusDays(1)
    }

    /** Sets (or clears) every habit's alarm. */
    fun scheduleAll(context: Context) {
        val habits = context.healthStore.current().habits
        habits.forEach { schedule(context, it) }
    }

    fun schedule(
        context: Context,
        habit: Habit,
    ) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val pending = alarmIntent(context, habit.id)
        val zone = ZoneId.systemDefault()
        val at = next(habit, LocalDateTime.now(zone))
        if (at == null) {
            alarms.cancel(pending)
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.atZone(zone).toInstant().toEpochMilli(), pending)
        }
    }

    fun cancel(
        context: Context,
        habitId: String,
    ) {
        context.getSystemService(AlarmManager::class.java).cancel(alarmIntent(context, habitId))
        NotificationManagerCompat.from(context).cancel(habitId.hashCode())
    }

    private fun alarmIntent(
        context: Context,
        habitId: String,
    ) = PendingIntent.getBroadcast(
        context,
        habitId.hashCode(),
        Intent(
            context,
            ReminderReceiver::class.java,
        ).setAction(ReminderReceiver.ACTION_REMIND).putExtra(ReminderReceiver.EXTRA_HABIT, habitId),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.channel_habits), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = context.getString(R.string.channel_habits_description)
            },
        )
    }

    /** Shows [habit]'s reminder if it's due today and not done. */
    fun remind(
        context: Context,
        habit: Habit,
    ) {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        val data = context.healthStore.current()
        if (!HabitProgress(habit, data.checkIns).due(LocalDate.now())) return
        ensureChannel(context)
        val id = habit.id.hashCode()
        val open =
            PendingIntent.getActivity(
                context,
                id,
                Intent(context, MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_HABIT, habit.id)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val done =
            PendingIntent.getBroadcast(
                context,
                id * 31 + 1,
                Intent(
                    context,
                    ReminderReceiver::class.java,
                ).setAction(ReminderReceiver.ACTION_DONE).putExtra(ReminderReceiver.EXTRA_HABIT, habit.id),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val notification =
            NotificationCompat
                .Builder(context, CHANNEL)
                .setSmallIcon(DesignR.drawable.ic_check_circle)
                .setContentTitle(habit.name)
                .setContentText(context.getString(R.string.reminder_text))
                .setContentIntent(open)
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .addAction(DesignR.drawable.ic_check, context.getString(R.string.mark_done), done)
                .build()
        NotificationManagerCompat.from(context).notify(id, notification)
    }
}

/** Alarms and the notification's Done button. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val habitId = intent.getStringExtra(EXTRA_HABIT) ?: return
        val store = context.healthStore
        val pending = goAsync()
        Thread {
            try {
                val habit = store.current().habit(habitId)
                when (intent.action) {
                    ACTION_REMIND -> {
                        if (habit != null) {
                            HabitReminders.remind(context, habit)
                            HabitReminders.schedule(context, habit)
                        }
                    }

                    ACTION_DONE -> {
                        store.update { it.checkIn(habitId, LocalDate.now(), 1) }
                        NotificationManagerCompat.from(context).cancel(habitId.hashCode())
                        // A placed widget shows the tick too.
                        runBlocking { HealthWidget.refresh(context) }
                    }
                }
            } finally {
                pending.finish()
            }
        }.start()
    }

    companion object {
        const val ACTION_REMIND = "io.github.michaelmassoni.tessera.health.REMIND"
        const val ACTION_DONE = "io.github.michaelmassoni.tessera.health.DONE"
        const val EXTRA_HABIT = "habit"
    }
}

/** After a restart, a time change or an update: sets the reminders again and reads the step counter. */
class RestartReceiver : BroadcastReceiver() {
    private companion object {
        val RESTART_ACTIONS =
            setOf(
                Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_MY_PACKAGE_REPLACED,
                Intent.ACTION_TIMEZONE_CHANGED,
                Intent.ACTION_TIME_CHANGED,
                // Allowed exact alarms: Critical reminders use them from now on.
                AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
            )
    }

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action !in RESTART_ACTIONS) return
        val pending = goAsync()
        Thread {
            try {
                HabitReminders.scheduleAll(context)
                MedicationReminders.showDue(context)
                WeeklySummary.schedule(context)
                WeightReminder.schedule(context)
                PhoneSteps.sync(context)
                // A workout in progress before a restart gets its live notification back.
                io.github.michaelmassoni.tessera.health.workout.WorkoutNotification
                    .update(context)
                // After an update the widget shows its loading layout until redrawn; a clock or zone change moves "today".
                runBlocking { HealthWidget.refresh(context) }
            } finally {
                pending.finish()
            }
        }.start()
    }
}
