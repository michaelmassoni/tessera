package io.github.michaelmassoni.tessera.phone.call

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.telecom.Call
import android.telecom.CallScreeningService
import android.telecom.TelecomManager
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import io.github.michaelmassoni.tessera.phone.MainActivity
import io.github.michaelmassoni.tessera.phone.R
import io.github.michaelmassoni.tessera.phone.data.PhoneRepository
import io.github.michaelmassoni.tessera.phone.data.ScreeningSettings
import io.github.michaelmassoni.tessera.phone.data.SpamReports
import io.github.michaelmassoni.tessera.phone.engine.Caller
import io.github.michaelmassoni.tessera.phone.engine.ScreenAction
import io.github.michaelmassoni.tessera.phone.engine.ScreenReason
import io.github.michaelmassoni.tessera.phone.engine.Screening
import io.github.michaelmassoni.tessera.phone.engine.SpamNumbers
import io.github.michaelmassoni.tessera.phone.engine.Verdict
import kotlin.concurrent.thread
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/**
 * Call screening (docs/phone.md, "Call screening"): Telecom asks the default phone app about each
 * incoming call before it rings, and gets an answer within five seconds.
 */
class ScreeningService : CallScreeningService() {
    override fun onScreenCall(details: Call.Details) {
        if (details.callDirection != Call.Details.DIRECTION_INCOMING) {
            respondToCall(details, CallResponse.Builder().build())
            return
        }
        // Contacts and the call log are read off the main thread; respondToCall may come from any thread.
        thread(name = "screening") {
            val verdict = runCatching { decide(details) }.getOrNull()
            val number = details.handle?.schemeSpecificPart.orEmpty()
            val response = CallResponse.Builder()
            when (verdict?.action) {
                ScreenAction.Silence -> {
                    response.setSilenceCall(true)
                    ScreenedCalls.silence(this, number)
                }

                ScreenAction.Decline -> {
                    response.setDisallowCall(true).setRejectCall(true).setSkipNotification(true)
                }

                ScreenAction.Ring, null -> {}
            }
            respondToCall(details, response.build())
            if (verdict?.action == ScreenAction.Decline) notifyDeclined(number, verdict.reason)
        }
    }

    private fun decide(details: Call.Details): Verdict {
        val rules = ScreeningSettings.get(this)
        if (!rules.active) return Verdict(ScreenAction.Ring)
        val number = details.handle?.schemeSpecificPart.orEmpty()
        val hidden = number.isBlank() || details.handlePresentation != TelecomManager.PRESENTATION_ALLOWED
        val home = home(this)
        val caller =
            if (hidden) {
                Caller(hidden = true)
            } else {
                val repo = PhoneRepository(contentResolver)
                val key = SpamNumbers.key(number, home)
                Caller(
                    hidden = false,
                    inContacts = repo.nameFor(number) != null,
                    reportedSpam = SpamNumbers.isReported(number, SpamReports(this).all(), home),
                    calledRecently =
                        rules.repeatCallers &&
                            repo.callersSince(System.currentTimeMillis() - Screening.REPEAT_WINDOW_MS).any {
                                SpamNumbers.key(it, home) == key
                            },
                )
            }
        return Screening.decide(rules, caller)
    }

    private fun notifyDeclined(
        number: String,
        reason: ScreenReason?,
    ) {
        ensureChannel(this)
        val title =
            if (number.isBlank()) {
                getString(R.string.screened_declined_hidden)
            } else {
                getString(R.string.screened_declined, PhoneNumberUtils.formatNumber(number, home(this)) ?: number)
            }
        val why =
            when (reason) {
                ScreenReason.Hidden -> R.string.screened_hidden
                ScreenReason.Spam -> R.string.screened_spam
                else -> R.string.screened_unknown
            }
        val builder =
            NotificationCompat
                .Builder(this, CHANNEL)
                .setSmallIcon(DesignR.drawable.ic_call)
                .setContentTitle(title)
                .setContentText(getString(why))
                .setCategory(NotificationCompat.CATEGORY_MISSED_CALL)
                .setAutoCancel(true)
                .setContentIntent(
                    PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE),
                )
        if (number.isNotBlank()) {
            // Opens the keypad with the number: calling back is the person's choice.
            val dial = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)).setPackage(packageName)
            builder.addAction(
                0,
                getString(R.string.call_back),
                PendingIntent.getActivity(this, number.hashCode(), dial, PendingIntent.FLAG_IMMUTABLE),
            )
        }
        try {
            NotificationManagerCompat.from(this).notify(number.hashCode(), builder.build())
        } catch (_: SecurityException) {
            // Notifications not allowed: the call log still shows the declined call.
        }
    }

    companion object {
        private const val CHANNEL = "screened_calls"

        fun ensureChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL) != null) return
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.channel_screened_calls), NotificationManager.IMPORTANCE_LOW),
            )
        }

        private fun home(context: Context): String =
            context
                .getSystemService(TelephonyManager::class.java)
                ?.networkCountryIso
                ?.uppercase()
                ?.ifBlank { null } ?: context.resources.configuration.locales[0]
                .country
    }
}

/**
 * Calls screening silenced, so the in-call service doesn't put them full screen. Screening and the
 * in-call service run in the same process; an entry is good for a minute.
 */
object ScreenedCalls {
    private val silenced = HashMap<String, Long>()

    fun silence(
        context: Context,
        number: String,
    ) = synchronized(silenced) { silenced[key(context, number)] = System.currentTimeMillis() }

    fun isSilenced(
        context: Context,
        number: String,
    ): Boolean =
        synchronized(silenced) {
            val at = silenced[key(context, number)] ?: return false
            System.currentTimeMillis() - at < WINDOW_MS
        }

    private fun key(
        context: Context,
        number: String,
    ): String =
        if (number.isBlank()) {
            ""
        } else {
            val home =
                context.resources.configuration.locales[0]
                    .country
            SpamNumbers.key(number, home) ?: number
        }

    private const val WINDOW_MS = 60_000L
}
