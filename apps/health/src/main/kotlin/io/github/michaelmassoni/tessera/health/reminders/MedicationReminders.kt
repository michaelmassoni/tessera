package io.github.michaelmassoni.tessera.health.reminders

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import io.github.michaelmassoni.tessera.health.MainActivity
import io.github.michaelmassoni.tessera.health.R
import io.github.michaelmassoni.tessera.health.engine.Dose
import io.github.michaelmassoni.tessera.health.engine.DoseGroup
import io.github.michaelmassoni.tessera.health.engine.DoseKey
import io.github.michaelmassoni.tessera.health.engine.DoseStatus
import io.github.michaelmassoni.tessera.health.engine.MedicationReminderPlan
import io.github.michaelmassoni.tessera.health.engine.critical
import io.github.michaelmassoni.tessera.health.medicationStore
import io.github.michaelmassoni.tessera.health.ui.doseText
import io.github.michaelmassoni.tessera.health.ui.timeText
import io.github.michaelmassoni.tessera.health.widget.HealthWidget
import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** What Android has turned off that Critical reminders need. */
enum class CriticalProblem {
    /** Notifications are off for Health. */
    Notifications,

    /** The Critical channel is off or silent. */
    Silenced,

    /** No exact alarms, so they can come late. */
    Late,
}

/**
 * Medication reminders (docs/health.md, Medications): one inexact alarm for the next alert of any dose, and an
 * exact one for the next of a Critical dose, where Android allows it (without that the first still comes, if
 * late). When either goes off, every dose with an alert since reminders were last looked at is shown, those due
 * together in one notification. Reads the file: call off the main thread.
 */
object MedicationReminders {
    const val CHANNEL = "medications"
    const val CRITICAL_CHANNEL = "medications-critical"
    private const val TAG = "dose"
    private const val PREFS = "medication-reminders"

    /** When reminders were last looked at: doses due up to then have had their reminder. */
    private const val CHECKED = "checked"

    /** When the alarm is set for, or 0. */
    private const val NEXT = "next"

    /** Snoozed doses, as "until dose". */
    private const val SNOOZED = "snoozed"

    private const val DAY_MS = 24 * 60 * 60 * 1000L

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun snoozed(
        context: Context,
        now: Long,
    ): Map<DoseKey, Long> =
        prefs(context)
            .getStringSet(SNOOZED, emptySet())
            .orEmpty()
            .mapNotNull { entry ->
                val until = entry.substringBefore(' ').toLongOrNull() ?: return@mapNotNull null
                DoseKey.parse(entry.substringAfter(' '))?.let { it to until }
            }
            // An old snooze no longer matters: its dose has left the checklist.
            .filter { (_, until) -> until > now - DAY_MS }
            .toMap()

    private fun plan(
        context: Context,
        now: Long,
        zone: ZoneId,
    ) = MedicationReminderPlan(context.medicationStore.current(), zone, snoozed(context, now))

    /** Hides a reminder for 10 minutes. */
    @Synchronized
    fun snooze(
        context: Context,
        keys: List<DoseKey>,
    ) {
        val now = System.currentTimeMillis()
        val until = now + MedicationReminderPlan.SNOOZE_MS
        val all = snoozed(context, now) + keys.associateWith { until }
        prefs(context).edit { putStringSet(SNOOZED, all.map { (key, at) -> "$at $key" }.toSet()) }
        val manager = context.getSystemService(NotificationManager::class.java)
        val shown = manager.activeNotifications.filter { it.tag == TAG }
        shown.filter { keys(it.notification).any(keys::contains) }.forEach { manager.cancel(TAG, it.id) }
        setAlarms(context, now, ZoneId.systemDefault())
    }

    /** The alarm, or after a restart, a clock change or an update: reminds of what's come due, and sets the next alarm. */
    @Synchronized
    fun showDue(context: Context) {
        StockReminders.check(context)
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        // Never looked before: nothing was missed.
        val checked = prefs(context).getLong(CHECKED, now)
        plan(context, now, zone).due(checked, now).forEach { notify(context, it, quiet = false) }
        prefs(context).edit { putLong(CHECKED, now) }
        setAlarms(context, now, zone)
    }

    /**
     * After medications or answers change: brings the notifications shown up to date and sets the
     * next alarm. A dose just added for earlier today isn't reminded of.
     */
    @Synchronized
    fun changed(context: Context) {
        refreshShown(context)
        StockReminders.check(context)
        val now = System.currentTimeMillis()
        val next = prefs(context).getLong(NEXT, 0)
        // The alarm is late (or was lost with a force stop): remind now.
        if (next in 1..now) return showDue(context)
        prefs(context).edit { putLong(CHECKED, now) }
        setAlarms(context, now, ZoneId.systemDefault())
    }

    private fun setAlarms(
        context: Context,
        now: Long,
        zone: ZoneId,
    ) {
        val plan = plan(context, now, zone)
        val next = plan.next(now)
        val critical = plan.next(now, criticalOnly = true)
        prefs(context).edit { putLong(NEXT, next ?: 0) }
        val alarms = context.getSystemService(AlarmManager::class.java)
        val any = alarmIntent(context, 0)
        if (next == null) alarms.cancel(any) else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, any)
        val exact = alarmIntent(context, 1)
        if (critical != null && alarms.canScheduleExactAlarms()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, critical, exact)
        } else {
            alarms.cancel(exact)
        }
    }

    private fun alarmIntent(
        context: Context,
        request: Int,
    ) = PendingIntent.getBroadcast(
        context,
        request,
        Intent(context, MedicationReceiver::class.java).setAction(MedicationReceiver.ACTION_REMIND),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun keys(notification: Notification): List<DoseKey> =
        notification.extras
            .getStringArray(MedicationReceiver.EXTRA_DOSES)
            .orEmpty()
            .mapNotNull(DoseKey::parse)

    /** Takes away reminders whose doses are all answered (or gone), and those doses from the ones that stay. */
    private fun refreshShown(context: Context) {
        val data = context.medicationStore.current()
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.activeNotifications.filter { it.tag == TAG }.forEach { shown ->
            val keys = keys(shown.notification)
            val critical = shown.notification.channelId == CRITICAL_CHANNEL
            // One whose level changed goes too: its reminders now come the other way.
            val left = keys.mapNotNull(data::dose).filter { it.log == null && it.medication.critical == critical }
            when {
                left.isEmpty() -> {
                    manager.cancel(TAG, shown.id)
                }

                left.size < keys.size -> {
                    notify(
                        context,
                        DoseGroup(left.first().date, left.first().time.minutes, left, critical, left.first().time.anyTime),
                        quiet = true,
                    )
                }
            }
        }
    }

    private fun ensureChannel(
        context: Context,
        critical: Boolean,
    ) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val id = if (critical) CRITICAL_CHANNEL else CHANNEL
        if (manager.getNotificationChannel(id) != null) return
        val name = context.getString(if (critical) R.string.channel_critical else R.string.channel_medications)
        val importance = if (critical) NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_DEFAULT
        manager.createNotificationChannel(
            NotificationChannel(id, name, importance).apply {
                description =
                    context.getString(if (critical) R.string.channel_critical_description else R.string.channel_medications_description)
                if (critical) {
                    // Played as an alarm: silent mode mutes notifications, not alarms, and Do Not Disturb lets them through by default.
                    val sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                    setSound(
                        sound,
                        AudioAttributes
                            .Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                    enableVibration(true)
                }
            },
        )
    }

    /** What keeps Critical reminders from coming loudly and on time, the worst first, or null. */
    fun problem(context: Context): CriticalProblem? {
        if (context.medicationStore
                .current()
                .medications
                .none { it.critical && it.current(LocalDate.now()) }
        ) {
            return null
        }
        ensureChannel(context, critical = true)
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = manager.getNotificationChannel(CRITICAL_CHANNEL)
        return when {
            !manager.areNotificationsEnabled() -> CriticalProblem.Notifications
            channel != null && channel.importance < NotificationManager.IMPORTANCE_DEFAULT -> CriticalProblem.Silenced
            !context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms() -> CriticalProblem.Late
            else -> null
        }
    }

    private fun notify(
        context: Context,
        group: DoseGroup,
        quiet: Boolean,
    ) {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        ensureChannel(context, group.critical)
        val id = group.id.hashCode()
        val keys = group.doses.map { it.key.toString() }.toTypedArray()

        fun answer(action: String) =
            PendingIntent.getBroadcast(
                context,
                id * 31 + action.hashCode(),
                Intent(context, MedicationReceiver::class.java).setAction(action).putExtra(MedicationReceiver.EXTRA_DOSES, keys),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val open =
            PendingIntent.getActivity(
                context,
                id,
                Intent(context, MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_MEDICATIONS, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val count = group.doses.size
        val title =
            if (group.anyTime) {
                context.resources.getQuantityString(R.plurals.dose_reminder_any_time, count)
            } else {
                context.resources.getQuantityString(R.plurals.dose_reminder, count, timeText(group.time))
            }

        fun builder(): NotificationCompat.Builder =
            NotificationCompat
                .Builder(context, if (group.critical) CRITICAL_CHANNEL else CHANNEL)
                .setSmallIcon(R.drawable.ic_pill)
                .setContentTitle(title)
                .setCategory(if (group.critical) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_REMINDER)
        val lines = group.doses.map { line(context, it) }
        val notification: Notification =
            builder()
                .setContentText(if (count == 1) lines.single() else group.doses.joinToString { it.medication.name })
                .setStyle(NotificationCompat.BigTextStyle().bigText(lines.joinToString("\n")))
                // What's taken is nobody else's business: a locked phone that hides sensitive notifications shows the time alone.
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(builder().build())
                .setContentIntent(open)
                // Opening Health isn't an answer, so a Critical one stays.
                .setAutoCancel(!group.critical)
                .setOnlyAlertOnce(quiet)
                .addExtras(Bundle().apply { putStringArray(MedicationReceiver.EXTRA_DOSES, keys) })
                .addAction(DesignR.drawable.ic_check, context.getString(R.string.dose_taken), answer(MedicationReceiver.ACTION_TAKEN))
                .addAction(DesignR.drawable.ic_close, context.getString(R.string.dose_skip), answer(MedicationReceiver.ACTION_SKIP))
                .apply {
                    if (group.critical) {
                        addAction(
                            DesignR.drawable.ic_snooze,
                            context.getString(R.string.dose_snooze),
                            answer(MedicationReceiver.ACTION_SNOOZE),
                        )
                    }
                }.build()
        try {
            NotificationManagerCompat.from(context).notify(TAG, id, notification)
        } catch (_: SecurityException) {
            // Notifications turned off between the check and here.
        }
    }

    private fun line(
        context: Context,
        dose: Dose,
    ): String = dose.medication.name + " · " + doseText(context.resources, dose)
}

/** The alarms, and a reminder's Taken, Skip and Snooze. */
class MedicationReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val pending = goAsync()
        Thread {
            try {
                val keys = intent.getStringArrayExtra(EXTRA_DOSES).orEmpty().mapNotNull(DoseKey::parse)
                val status =
                    when (intent.action) {
                        ACTION_TAKEN -> DoseStatus.Taken
                        ACTION_SKIP -> DoseStatus.Skipped
                        else -> null
                    }
                if (intent.action == ACTION_SNOOZE) {
                    MedicationReminders.snooze(context, keys)
                } else if (status == null) {
                    MedicationReminders.showDue(context)
                } else {
                    context.medicationStore.update { it.answer(keys, status, LocalDateTime.now(), ZoneId.systemDefault()) }
                    MedicationReminders.changed(context)
                    // A placed widget shows the answer too.
                    runBlocking { HealthWidget.refresh(context) }
                }
            } finally {
                pending.finish()
            }
        }.start()
    }

    companion object {
        const val ACTION_REMIND = "io.github.michaelmassoni.tessera.health.REMIND_DOSES"
        const val ACTION_TAKEN = "io.github.michaelmassoni.tessera.health.DOSES_TAKEN"
        const val ACTION_SKIP = "io.github.michaelmassoni.tessera.health.DOSES_SKIP"
        const val ACTION_SNOOZE = "io.github.michaelmassoni.tessera.health.DOSES_SNOOZE"
        const val EXTRA_DOSES = "io.github.michaelmassoni.tessera.health.DOSES"
    }
}
