package io.github.michaelmassoni.tessera.wallet.data

import android.content.Context
import androidx.core.content.edit

/** Display settings (Settings > Display). */
class Display(
    context: Context,
) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Full brightness while a card is open (docs/wallet.md, Card). */
    var brighten: Boolean
        get() = prefs.getBoolean(BRIGHTEN, true)
        set(value) = prefs.edit { putBoolean(BRIGHTEN, value) }

    private companion object {
        const val BRIGHTEN = "brighten"
    }
}
