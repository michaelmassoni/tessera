package io.github.michaelmassoni.tessera.messages.data

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri

/**
 * The result of sending one SMS part. The outcome is recorded on the message (as the default SMS
 * app) or in the [SentLog], and the first part to fail says so ([Notifier.notSent]).
 */
class SentReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val ok = resultCode == Activity.RESULT_OK
        inBackground { finished(context, intent, ok) }
    }

    companion object {
        const val EXTRA_ROW = "row"
        const val EXTRA_LOG = "log"
        const val EXTRA_ADDRESSES = "addresses"
        const val EXTRA_TEXT = "text"

        /** Enough of a message to recognise it by in a notification. */
        const val PREVIEW = 200

        internal fun finished(
            context: Context,
            intent: Intent,
            ok: Boolean,
        ) {
            val row = intent.getStringExtra(EXTRA_ROW)?.toUri()
            val log = intent.getLongExtra(EXTRA_LOG, -1)
            val store = MessageStore(context)
            val failedNow =
                when {
                    // The database can refuse the write (no longer the default app): still say it failed.
                    row != null -> runCatching { store.setSmsSent(row, ok) }.getOrDefault(!ok)

                    ok -> false

                    log >= 0 -> SentLog(context).setFailed(log)

                    else -> true
                }
            if (failedNow) notSent(context, intent, row?.let(store::threadOf))
        }

        /** Reports the message described by [intent]'s extras. */
        internal fun notSent(
            context: Context,
            intent: Intent,
            thread: Long?,
        ) {
            val addresses = intent.getStringArrayExtra(EXTRA_ADDRESSES)?.toList() ?: return
            Notifier(context).notSent(
                thread ?: MessagesRepository(context).threadFor(addresses),
                addresses,
                intent.getStringExtra(EXTRA_TEXT).orEmpty(),
            )
        }
    }
}
