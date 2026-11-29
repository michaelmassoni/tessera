package io.github.michaelmassoni.tessera.authenticator.data

import android.app.KeyguardManager
import android.content.Context
import androidx.core.content.edit

/** How long the app may be away before it locks again. */
enum class LockAfter(
    val millis: Long,
) {
    Immediately(0),
    OneMinute(60_000),
    FiveMinutes(300_000),
}

/** The Security settings (docs/authenticator.md). */
class Security(
    context: Context,
) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Locked with fingerprint, face or the screen lock; never on without a screen lock to unlock with. */
    var lock: Boolean
        get() = prefs.getBoolean(LOCK, false) && canLock()
        set(value) = prefs.edit { putBoolean(LOCK, value) }

    var lockAfter: LockAfter
        get() = LockAfter.entries.firstOrNull { it.name == prefs.getString(LOCK_AFTER, null) } ?: LockAfter.OneMinute
        set(value) = prefs.edit { putString(LOCK_AFTER, value.name) }

    var allowScreenshots: Boolean
        get() = prefs.getBoolean(SCREENSHOTS, false)
        set(value) = prefs.edit { putBoolean(SCREENSHOTS, value) }

    fun canLock(): Boolean = app.getSystemService(KeyguardManager::class.java).isDeviceSecure

    private companion object {
        const val LOCK = "lock"
        const val LOCK_AFTER = "lock_after"
        const val SCREENSHOTS = "allow_screenshots"
    }
}
