package io.github.michaelmassoni.tessera.recorder.data

import android.content.Context
import androidx.core.content.edit

/** Settings > Transcription: whether new recordings are transcribed after Stop. */
object Transcription {
    private const val PREFS = "settings"
    private const val KEY = "transcribe"

    fun enabled(context: Context): Boolean = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)

    fun setEnabled(
        context: Context,
        enabled: Boolean,
    ) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean(KEY, enabled) }
}
