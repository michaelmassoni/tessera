package io.github.michaelmassoni.tessera.sports.live

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.edit
import androidx.core.net.toUri

/**
 * Whether the app's battery use is Unrestricted: only then does Android let [LiveService] start
 * from the background, so a live score keeps up without the app being opened (docs/sports.md).
 */
object LiveBattery {
    private const val PREFS = "live"
    private const val KEY_ASKED = "battery_asked"

    fun unrestricted(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true

    /** Asks Android to let the app run in the background (a system dialog). */
    @SuppressLint("BatteryLife") // The live score's whole job is keeping up in the background; docs/sports.md.
    fun ask(context: Context) {
        val request = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:${context.packageName}".toUri())
        val fallback = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        val _ = runCatching { context.startActivity(request) }.recoverCatching { context.startActivity(fallback) }
    }

    /** Asks once, when live scores are first turned on; Settings offers it again after that. */
    fun askOnce(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (unrestricted(context) || prefs.getBoolean(KEY_ASKED, false)) return
        prefs.edit { putBoolean(KEY_ASKED, true) }
        ask(context)
    }
}
