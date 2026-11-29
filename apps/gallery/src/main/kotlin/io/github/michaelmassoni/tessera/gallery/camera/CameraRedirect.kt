package io.github.michaelmassoni.tessera.gallery.camera

/**
 * When to take over a camera's thumbnail (docs/gallery.md, Pixel Camera thumbnails): Pixel Camera
 * opens Google Photos by name, so the only sign is the window that comes up. Plain Kotlin, tested.
 */
object CameraRedirect {
    const val PHOTOS = "com.google.android.apps.photos"

    /**
     * Whether the window now in front ([pkg], [cls]) is Google Photos opened from a camera's
     * thumbnail: Photos' own viewer, or Android's "Photos is paused" notice when Photos is paused,
     * straight after a camera app ([previous]) was in front.
     */
    fun shouldRedirect(
        previous: String?,
        pkg: String,
        cls: String,
        photosPaused: Boolean,
        isCamera: (String) -> Boolean,
    ): Boolean {
        if (previous == null || !isCamera(previous)) return false
        val photosViewer = pkg == PHOTOS && cls.endsWith("Activity")
        // Android's notice for a paused app; it belongs to the system ("android").
        val pausedNotice = photosPaused && pkg == "android" && cls.endsWith("SuspendedAppActivity")
        return photosViewer || pausedNotice
    }

    /**
     * Which app was in front before this window, for [shouldRedirect]: system furniture (the status
     * bar, the keyboard, Gallery's own overlay) doesn't count.
     */
    fun tracks(
        pkg: String,
        own: String,
    ): Boolean = pkg != own && pkg != "com.android.systemui" && pkg != "android" && !pkg.contains("inputmethod")

    /** Pixel Camera, and any app that's a camera by its intents. */
    fun knownCamera(pkg: String): Boolean = pkg == "com.google.android.GoogleCamera" || pkg.startsWith("com.google.android.apps.camera")
}
