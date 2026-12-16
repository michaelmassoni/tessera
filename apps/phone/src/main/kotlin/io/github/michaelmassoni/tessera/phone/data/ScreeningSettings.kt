package io.github.michaelmassoni.tessera.phone.data

import android.content.Context
import androidx.core.content.edit
import io.github.michaelmassoni.tessera.phone.engine.ScreenAction
import io.github.michaelmassoni.tessera.phone.engine.ScreeningRules

/** Settings > Call screening, in preferences (so it's in Tessera backups). */
object ScreeningSettings {
    private const val PREFS = "screening"

    fun get(context: Context): ScreeningRules {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        fun action(key: String) =
            p.getString(key, null)?.let { v -> ScreenAction.entries.firstOrNull { it.name == v } } ?: ScreenAction.Ring
        return ScreeningRules(
            unknown = action(UNKNOWN),
            hidden = action(HIDDEN),
            spam = action(SPAM),
            repeatCallers = p.getBoolean(REPEAT, true),
        )
    }

    fun set(
        context: Context,
        rules: ScreeningRules,
    ) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
        putString(UNKNOWN, rules.unknown.name)
        putString(HIDDEN, rules.hidden.name)
        putString(SPAM, rules.spam.name)
        putBoolean(REPEAT, rules.repeatCallers)
    }

    private const val UNKNOWN = "unknown"
    private const val HIDDEN = "hidden"
    private const val SPAM = "spam"
    private const val REPEAT = "repeat_callers"
}
