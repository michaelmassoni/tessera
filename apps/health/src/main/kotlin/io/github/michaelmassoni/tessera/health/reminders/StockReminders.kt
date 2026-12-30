package io.github.michaelmassoni.tessera.health.reminders

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import io.github.michaelmassoni.tessera.health.MainActivity
import io.github.michaelmassoni.tessera.health.R
import io.github.michaelmassoni.tessera.health.engine.Medication
import io.github.michaelmassoni.tessera.health.engine.Supply
import io.github.michaelmassoni.tessera.health.engine.runningLow
import io.github.michaelmassoni.tessera.health.medicationStore
import io.github.michaelmassoni.tessera.health.ui.coversText
import io.github.michaelmassoni.tessera.health.ui.leftText
import java.time.LocalDate

/**
 * Says once that a medication is running low (docs/health.md, Stock), and again only after a refill has
 * run down. Looked at whenever medications or answers change and when a reminder goes off. Reads the file:
 * call off the main thread.
 */
object StockReminders {
    const val CHANNEL = "medications-stock"
    private const val TAG = "stock"
    private const val PREFS = "medication-stock"

    /** The medications already told of. */
    private const val TOLD = "told"

    @Synchronized
    fun check(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val told = prefs.getStringSet(TOLD, emptySet()).orEmpty()
        val low =
            context.medicationStore
                .current()
                .runningLow(LocalDate.now())
                .associateBy { (medication, _) -> medication.id }
        // Refilled, stopped or deleted: the notification has nothing more to say.
        (told - low.keys).forEach { NotificationManagerCompat.from(context).cancel(TAG, it.hashCode()) }
        // One that couldn't be shown is tried again next time.
        val shown = (low - told).values.filter { (medication, supply) -> notify(context, medication, supply) }.map { it.first.id }
        val now = (told intersect low.keys) + shown
        if (now != told) prefs.edit { putStringSet(TOLD, now) }
    }

    private fun notify(
        context: Context,
        medication: Medication,
        supply: Supply,
    ): Boolean {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return false
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.channel_stock), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = context.getString(R.string.channel_stock_description)
            },
        )
        val id = medication.id.hashCode()
        val open =
            PendingIntent.getActivity(
                context,
                id,
                Intent(context, MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_MEDICATIONS, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

        fun builder(title: String): NotificationCompat.Builder =
            NotificationCompat
                .Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_pill)
                .setContentTitle(title)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
        val text = listOfNotNull(leftText(context.resources, supply), coversText(context.resources, supply)).distinct().joinToString(" · ")
        val notification =
            builder(context.getString(R.string.running_low_named, medication.name))
                .setContentText(text)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                // A locked phone that hides sensitive notifications doesn't name it.
                .setPublicVersion(builder(context.getString(R.string.running_low_public)).build())
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
        return try {
            manager.notify(TAG, id, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }
}
