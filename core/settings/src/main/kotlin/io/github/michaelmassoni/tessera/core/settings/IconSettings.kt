package io.github.michaelmassoni.tessera.core.settings

/**
 * Launcher icon styles, all built into the app and switched with activity aliases, in the order
 * Settings lists them. [Light] is the default. See docs/decisions.md (2026-12-16, app icons).
 */
enum class IconStyle {
    Light,
    Colour,
    Dark,
    ;

    companion object {
        /**
         * The style stored under [name], including names from earlier versions: "Default" was
         * [Colour], and "Custom" (a pinned home-screen shortcut, since removed) kept the colour
         * icon in the app list. Nothing stored means [Light].
         */
        fun parse(name: String?): IconStyle =
            when (name) {
                "Default", "Custom" -> Colour
                else -> entries.firstOrNull { it.name == name } ?: Light
            }
    }
}

data class IconSettings(
    val style: IconStyle = IconStyle.Light,
)

/** The activity-alias names an app declares, one per style (see the app's manifest). */
object LauncherAliases {
    /**
     * [IconStyle.Colour] keeps the alias name `LauncherDefault` from when it was the default:
     * renaming an alias drops the icon from home screens.
     */
    fun className(
        packageName: String,
        style: IconStyle,
    ): String =
        when (style) {
            IconStyle.Light -> "$packageName.LauncherLight"
            IconStyle.Colour -> "$packageName.LauncherDefault"
            IconStyle.Dark -> "$packageName.LauncherDark"
        }

    /** All aliases, with whether each should be enabled for [style]. Exactly one is enabled. */
    fun states(
        packageName: String,
        style: IconStyle,
    ): List<Pair<String, Boolean>> = IconStyle.entries.map { className(packageName, it) to (it == style) }
}
