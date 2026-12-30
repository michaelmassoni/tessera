package io.github.michaelmassoni.tessera.health.widget

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.michaelmassoni.tessera.health.engine.WidgetList

/** One placed Health widget's settings, kept in its Glance state (each widget has its own). */
data class HealthWidgetSettings(
    /** The "Today" heading. */
    val showHeading: Boolean = true,
    val showSteps: Boolean = true,
    val list: WidgetList = WidgetList.All,
    /** Leaves today's done habits out. */
    val hideDoneHabits: Boolean = false,
    /** Leaves today's taken doses out. */
    val hideTakenDoses: Boolean = false,
) {
    fun write(prefs: MutablePreferences) {
        prefs[HEADING] = showHeading
        prefs[STEPS] = showSteps
        prefs[LIST] = list.name
        prefs[HIDE_HABITS] = hideDoneHabits
        prefs[HIDE_DOSES] = hideTakenDoses
    }

    companion object {
        private val HEADING = booleanPreferencesKey("show_heading")
        private val STEPS = booleanPreferencesKey("show_steps")
        private val LIST = stringPreferencesKey("list")
        private val HIDE_HABITS = booleanPreferencesKey("hide_done_habits")
        private val HIDE_DOSES = booleanPreferencesKey("hide_taken_doses")

        fun from(prefs: Preferences?): HealthWidgetSettings =
            HealthWidgetSettings(
                showHeading = prefs?.get(HEADING) ?: true,
                showSteps = prefs?.get(STEPS) ?: true,
                list = WidgetList.entries.firstOrNull { it.name == prefs?.get(LIST) } ?: WidgetList.All,
                hideDoneHabits = prefs?.get(HIDE_HABITS) ?: false,
                hideTakenDoses = prefs?.get(HIDE_DOSES) ?: false,
            )
    }
}
