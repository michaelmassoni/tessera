package io.github.michaelmassoni.tessera.messages.data

import android.content.Context
import android.net.Uri
import android.provider.Telephony
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import io.github.michaelmassoni.tessera.messages.engine.Sims

/** The SIMs in the phone, and the one a message goes out on. Blocking: call off the main thread. */
class SimCards(
    private val context: Context,
) {
    /** None if Android won't say: messages then go out on its default SIM, as with a single one. */
    fun current(): Sims =
        try {
            val active =
                context
                    .getSystemService(SubscriptionManager::class.java)
                    .activeSubscriptionInfoList
                    .orEmpty()
                    // A data-only plan the carrier switches to by itself.
                    .filterNot { it.isOpportunistic }
                    .map { Triple(it.subscriptionId, it.simSlotIndex, it.displayName?.toString().orEmpty()) }
            Sims(Sims.named(active), SmsManager.getDefaultSmsSubscriptionId())
        } catch (_: SecurityException) {
            Sims()
        } catch (_: UnsupportedOperationException) {
            // No telephony.
            Sims()
        }

    /** The SIM for a message in [thread]: [picked] if it's still here, else as [Sims.pick]. */
    fun forSending(
        picked: Int?,
        thread: () -> Long?,
    ): Int {
        val sims = current()
        if (!sims.choice) return Sims.NONE
        if (picked != null && sims.byId(picked) != null) return picked
        return sims.pick(null, thread()?.let(::used).orEmpty())
    }

    /** The SIMs of the newest messages in [thread], newest first. */
    private fun used(thread: Long): List<Int> {
        // MMS dates are in seconds.
        val sms = used(Telephony.Sms.CONTENT_URI, thread, 1)
        val mms = used(Telephony.Mms.CONTENT_URI, thread, 1000)
        return (sms + mms).sortedByDescending { it.first }.map { it.second }
    }

    private fun used(
        table: Uri,
        thread: Long,
        unit: Long,
    ): List<Pair<Long, Int>> =
        runCatching {
            context.contentResolver
                .query(
                    table,
                    arrayOf(Telephony.Sms.DATE, Telephony.Sms.SUBSCRIPTION_ID),
                    "${Telephony.Sms.THREAD_ID} = ?",
                    arrayOf(thread.toString()),
                    "date DESC LIMIT $RECENT",
                )?.use { c -> buildList { while (c.moveToNext()) add(c.getLong(0) * unit to c.getInt(1)) } }
        }.getOrNull().orEmpty()

    fun smsManager(sim: Int): SmsManager {
        val default = context.getSystemService(SmsManager::class.java)
        return if (sim >= 0) default.createForSubscriptionId(sim) else default
    }

    private companion object {
        const val RECENT = 20
    }
}
