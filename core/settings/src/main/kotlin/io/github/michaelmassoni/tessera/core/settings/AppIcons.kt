package io.github.michaelmassoni.tessera.core.settings

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes

/**
 * What an app tells `core:settings` about its launcher icon.
 *
 * @param glyph the icon's foreground: a 108dp adaptive-icon layer drawn in white, the same
 *   drawable the launcher icon and the monochrome (themed) layer use.
 * @param colors background and foreground colour resources of each style. They must be the
 *   colours of the matching `mipmap/ic_launcher_*` icons, so the previews match.
 */
data class LauncherIcon(
    @param:DrawableRes val glyph: Int,
    val colors: Map<IconStyle, Pair<Int, Int>>,
) {
    companion object {
        fun of(
            @DrawableRes glyph: Int,
            @ColorRes colourBackground: Int,
            @ColorRes lightBackground: Int,
            @ColorRes lightForeground: Int,
            @ColorRes darkBackground: Int,
            @ColorRes darkForeground: Int,
            @ColorRes colourForeground: Int = android.R.color.white,
        ) = LauncherIcon(
            glyph,
            mapOf(
                IconStyle.Light to (lightBackground to lightForeground),
                IconStyle.Colour to (colourBackground to colourForeground),
                IconStyle.Dark to (darkBackground to darkForeground),
            ),
        )
    }
}

/**
 * Enables the launcher alias for [style] and disables the others.
 *
 * Disabling the alias a task was started from makes Android close that task, so this runs only
 * when the app goes to the background (see [setTesseraContent]), never while the user is in it.
 * Launchers update within a few seconds; some drop the icon from the home screen.
 */
internal fun applyLauncherAlias(
    context: Context,
    style: IconStyle,
) {
    val pm = context.packageManager
    // Enable the new alias first so the app always has a launcher entry.
    LauncherAliases.states(context.packageName, style).sortedByDescending { it.second }.forEach { (name, enabled) ->
        val state = if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        val component = ComponentName(context.packageName, name)
        if (pm.getComponentEnabledSetting(component) != state) {
            pm.setComponentEnabledSetting(component, state, PackageManager.DONT_KILL_APP)
        }
    }
}
