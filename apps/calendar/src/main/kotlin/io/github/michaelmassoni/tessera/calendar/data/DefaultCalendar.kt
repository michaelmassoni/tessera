package io.github.michaelmassoni.tessera.calendar.data

import android.content.Context
import androidx.core.content.edit

/** The Default calendar setting: where new events go. Unset means the first shown calendar. */
object DefaultCalendar {
    private const val PREFS = "events"
    private const val KEY = "default_calendar"

    fun get(context: Context): Long? =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong(KEY, 0L)
            .takeIf { it != 0L }

    fun set(
        context: Context,
        id: Long?,
    ) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
        if (id == null) remove(KEY) else putLong(KEY, id)
    }
}
