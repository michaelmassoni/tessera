package io.github.michaelmassoni.tessera.messages.data

import android.content.Context
import androidx.core.content.edit

/** Messages' own settings (Settings > Sending, Conversations). */
class MessagesPrefs(
    context: Context,
) {
    private val prefs = context.applicationContext.getSharedPreferences("messages_settings", Context.MODE_PRIVATE)

    /** Ask the carrier to report when a text reaches the other phone. Off by default, as in most apps. */
    var deliveryReports: Boolean
        get() = prefs.getBoolean(KEY_DELIVERY, false)
        set(value) = prefs.edit { putBoolean(KEY_DELIVERY, value) }

    /** Show the texts an iPhone sends for its reactions as emoji on the message (docs/messages.md). */
    var iphoneReactions: Boolean
        get() = prefs.getBoolean(KEY_REACTIONS, true)
        set(value) = prefs.edit { putBoolean(KEY_REACTIONS, value) }

    private companion object {
        const val KEY_REACTIONS = "iphone_reactions"
        const val KEY_DELIVERY = "delivery_reports"
    }
}
