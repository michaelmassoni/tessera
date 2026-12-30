package io.github.michaelmassoni.tessera.health.reminders

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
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
import io.github.michaelmassoni.tessera.health.medicationStore
import io.github.michaelmassoni.tessera.health.ui.doseText
import io.github.michaelmassoni.tessera.health.ui.timeText
import io.github.michaelmassoni.tessera.health.widget.HealthWidget
import kotlinx.coroutines.runBlocking
import java.time.LocalDateTime
import java.time.ZoneId
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/**
 * Medication reminders (docs/health.md, Medications): one inexact alarm, for the next unanswered
 * dose; when it goes off, every dose that came due since reminders were last looked at is shown,
 * those due together in one notification. Reads the file: call off the main thread.
 */
object MedicationReminders {
    const val CHANNEL = "medications"
    private const val TAG = "dose"
    private const val PREFS = "medication-reminders"

    /** When reminders were last looked at: doses due up to then have had their reminder. */
    private const val CHECKED = "checked"

    /** When the alarm is set for, or 0. */
    private const val NEXT = "next"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The alarm, or after a restart, a clock change or an update: reminds of what's come due, and sets the next alarm. */
    @Synchronized
    fun showDue(context: Context) {
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val data = context.medicationStore.current()
        // Never looked before: nothing was missed.
        val checked = prefs(context).getLong(CHECKED, now)
        MedicationReminderPlan.due(data, checked, now, zone).forEach { notify(context, it, quiet = false) }
        prefs(context).edit { putLong(CHECKED, now) }
        setAlarm(context, now, zone)
    }

    /**
     * After medications or answers change: brings the notifications shown up to date and sets the
     * next alarm. A dose just added for earlier today isn't reminded of.
     */
    @Synchronized
    fun changed(context: Context) {
        refreshShown(context)
        val now = System.currentTimeMillis()
        val next = prefs(context).getLong(NEXT, 0)
        // The alarm is late (or was lost with a force stop): remind now.
        if (next in 1..now) return showDue(context)
        prefs(context).edit { putLong(CHECKED, now) }
        setAlarm(context, now, ZoneId.systemDefault())
    }

    private fun setAlarm(
        context: Context,
        now: Long,
        zone: ZoneId,
    ) {
        val next = MedicationReminderPlan.next(context.medicationStore.current(), now, zone)
        prefs(context).edit { putLong(NEXT, next ?: 0) }
        val alarms = context.getSystemService(AlarmManager::class.java)
        val pending =
            PendingIntent.getBroadcast(
                context,
                0,
                Intent(context, MedicationReceiver::class.java).setAction(MedicationReceiver.ACTION_REMIND),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        if (next == null) alarms.cancel(pending) else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pending)
    }

    /** Takes away reminders whose doses are all answered (or gone), and those doses from the ones that stay. */
    private fun refreshShown(context: Context) {
        val data = context.medicationStore.current()
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.activeNotifications.filter { it.tag == TAG }.forEach { shown ->
            val keys =
                shown.notification.extras
                    .getStringArray(MedicationReceiver.EXTRA_DOSES)
                    .orEmpty()
                    .mapNotNull(DoseKey::parse)
            val left = keys.mapNotNull(data::dose).filter { it.log == null }
            when {
                left.isEmpty() -> manager.cancel(TAG, shown.id)
                left.size < keys.size -> notify(context, DoseGroup(left.first().date, left.first().time.minutes, left), quiet = true)
            }
        }
    }

    private fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.channel_medications), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = context.getString(R.string.channel_medications_description)
            },
        )
    }

    private fun notify(
        context: Context,
        group: DoseGroup,
        quiet: Boolean,
    ) {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        ensureChannel(context)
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
        val title = context.resources.getQuantityString(R.plurals.dose_reminder, count, timeText(group.time))

        fun builder(): NotificationCompat.Builder =
            NotificationCompat
                .Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_pill)
                .setContentTitle(title)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
        val lines = group.doses.map { line(context, it) }
        val notification: Notification =
            builder()
                .setContentText(if (count == 1) lines.single() else group.doses.joinToString { it.medication.name })
                .setStyle(NotificationCompat.BigTextStyle().bigText(lines.joinToString("\n")))
                // What's taken is nobody else's business: a locked phone that hides sensitive notifications shows the time alone.
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(builder().build())
                .setContentIntent(open)
                .setAutoCancel(true)
                .setOnlyAlertOnce(quiet)
                .addExtras(Bundle().apply { putStringArray(MedicationReceiver.EXTRA_DOSES, keys) })
                .addAction(DesignR.drawable.ic_check, context.getString(R.string.dose_taken), answer(MedicationReceiver.ACTION_TAKEN))
                .addAction(DesignR.drawable.ic_close, context.getString(R.string.dose_skip), answer(MedicationReceiver.ACTION_SKIP))
                .build()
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

/** The alarm, and a reminder's Taken and Skip. */
class MedicationReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val pending = goAsync()
        Thread {
            try {
                val status =
                    when (intent.action) {
                        ACTION_TAKEN -> DoseStatus.Taken
                        ACTION_SKIP -> DoseStatus.Skipped
                        else -> null
                    }
                if (status == null) {
                    MedicationReminders.showDue(context)
                } else {
                    val keys = intent.getStringArrayExtra(EXTRA_DOSES).orEmpty().mapNotNull(DoseKey::parse)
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
        const val EXTRA_DOSES = "io.github.michaelmassoni.tessera.health.DOSES"
    }
}
