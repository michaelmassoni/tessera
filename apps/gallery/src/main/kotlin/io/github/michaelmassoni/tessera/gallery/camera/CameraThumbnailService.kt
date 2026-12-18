package io.github.michaelmassoni.tessera.gallery.camera

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import io.github.michaelmassoni.tessera.gallery.MainActivity

/**
 * Opens Pixel Camera's thumbnail in Gallery (docs/gallery.md, Pixel Camera thumbnails). Pixel
 * Camera sends the photo just taken to Google Photos by name; this service, which the user turns on
 * in Android's accessibility settings, sees only which app's window comes to the front (no window
 * content). When Google Photos (or Android's "Photos is paused" notice) follows the camera, it goes
 * back out of it, under a moment's cover, and opens the newest camera photo in Gallery's viewer.
 */
class CameraThumbnailService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    private var previous: String? = null
    private var lastRedirect = 0L
    private var cover: View? = null
    private var cameras: Set<String> = emptySet()

    override fun onServiceConnected() {
        // Apps that are cameras by their intents, besides Pixel Camera itself.
        cameras =
            packageManager
                .queryIntentActivities(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA), 0)
                .map { it.activityInfo.packageName }
                .toSet()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        val cls = event.className?.toString().orEmpty()
        if (pkg == packageName) {
            removeCover()
            return
        }
        val redirect =
            CameraRedirect.shouldRedirect(previous, pkg, cls, photosPaused()) { it in cameras || CameraRedirect.knownCamera(it) }
        if (CameraRedirect.tracks(pkg, packageName)) previous = pkg
        if (!redirect || locked()) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastRedirect < DEBOUNCE_MS) return
        lastRedirect = now
        redirect()
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        removeCover()
        super.onDestroy()
    }

    private fun redirect() {
        showCover()
        // Out of Google Photos (it opened in the camera's task), then into Gallery.
        performGlobalAction(GLOBAL_ACTION_BACK)
        main.postDelayed({
            val intent =
                Intent(this, MainActivity::class.java)
                    .setAction(MainActivity.ACTION_CAMERA_ROLL)
                    .putExtra(MainActivity.EXTRA_ITEM, newestCameraItem() ?: -1L)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            runCatching { startActivity(intent) }.onFailure { removeCover() }
        }, OPEN_DELAY_MS)
        main.postDelayed(::removeCover, COVER_MAX_MS)
    }

    /** The newest photo or video in the camera's folder, by MediaStore id (Gallery's own ids). */
    private fun newestCameraItem(): Long? {
        val uri = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
        val types =
            "(${MediaStore.Files.FileColumns.MEDIA_TYPE}=${MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE} OR " +
                "${MediaStore.Files.FileColumns.MEDIA_TYPE}=${MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO})"

        fun query(selection: String): Long? =
            runCatching {
                contentResolver
                    .query(
                        uri,
                        arrayOf(MediaStore.Files.FileColumns._ID),
                        selection,
                        null,
                        "${MediaStore.Files.FileColumns.DATE_ADDED} DESC, ${MediaStore.Files.FileColumns._ID} DESC",
                    )?.use { if (it.moveToFirst()) it.getLong(0) else null }
            }.getOrNull()
        return query("$types AND ${MediaStore.Files.FileColumns.RELATIVE_PATH} LIKE 'DCIM/Camera%'") ?: query(types)
    }

    private fun photosPaused(): Boolean =
        runCatching {
            packageManager.getApplicationInfo(CameraRedirect.PHOTOS, 0).flags and ApplicationInfo.FLAG_SUSPENDED != 0
        }.getOrDefault(false)

    /** The secure camera over the lock screen: Gallery stays out of it. */
    private fun locked(): Boolean = getSystemService(KeyguardManager::class.java).isKeyguardLocked

    /** A plain cover while Photos goes and Gallery comes, so Photos doesn't flash up. */
    private fun showCover() {
        if (cover != null) return
        val view = View(this).apply { setBackgroundColor(android.graphics.Color.BLACK) }
        val params =
            WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.OPAQUE,
            )
        runCatching { getSystemService(WindowManager::class.java).addView(view, params) }.onSuccess { cover = view }
    }

    private fun removeCover() {
        val view = cover ?: return
        cover = null
        val _ = runCatching { getSystemService(WindowManager::class.java).removeView(view) }
    }

    companion object {
        private const val DEBOUNCE_MS = 1_500L
        private const val OPEN_DELAY_MS = 60L
        private const val COVER_MAX_MS = 2_500L

        /** Whether the user has turned the service on in Android's accessibility settings. */
        fun isOn(context: Context): Boolean {
            val enabled =
                android.provider.Settings.Secure
                    .getString(context.contentResolver, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                    .orEmpty()
            return enabled.split(':').any { it.startsWith(context.packageName + "/") && it.endsWith("CameraThumbnailService") }
        }

        /** Google Photos' state, for Settings: what's needed is installed and enabled, or paused. */
        fun photosState(context: Context): PhotosState =
            runCatching {
                val info = context.packageManager.getApplicationInfo(CameraRedirect.PHOTOS, PackageManager.MATCH_DISABLED_COMPONENTS)
                when {
                    !info.enabled -> PhotosState.Disabled
                    info.flags and ApplicationInfo.FLAG_SUSPENDED != 0 -> PhotosState.Paused
                    else -> PhotosState.On
                }
            }.getOrDefault(PhotosState.Missing)
    }
}

/** Google Photos as the redirect needs it: [On] or [Paused] work; [Disabled] and [Missing] don't. */
enum class PhotosState { On, Paused, Disabled, Missing }
