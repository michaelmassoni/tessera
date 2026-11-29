package io.github.michaelmassoni.tessera.gallery.camera

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraRedirectTest {
    private val camera = "com.google.android.GoogleCamera"
    private val isCamera = { pkg: String -> CameraRedirect.knownCamera(pkg) }

    @Test fun `Photos opened from the camera is taken over`() {
        assertTrue(
            CameraRedirect.shouldRedirect(
                camera,
                CameraRedirect.PHOTOS,
                "com.google.android.apps.photos.pager.HostPhotoPagerActivity",
                false,
                isCamera,
            ),
        )
    }

    @Test fun `the paused notice counts only when Photos is paused`() {
        val cls = "com.android.internal.app.SuspendedAppActivity"
        assertTrue(CameraRedirect.shouldRedirect(camera, "android", cls, true, isCamera))
        assertFalse(CameraRedirect.shouldRedirect(camera, "android", cls, false, isCamera))
    }

    @Test fun `Photos opened any other way is left alone`() {
        val cls = "com.google.android.apps.photos.home.HomeActivity"
        assertFalse(CameraRedirect.shouldRedirect("com.google.android.apps.nexuslauncher", CameraRedirect.PHOTOS, cls, false, isCamera))
        assertFalse(CameraRedirect.shouldRedirect(null, CameraRedirect.PHOTOS, cls, false, isCamera))
        // A dialog inside Photos isn't its viewer.
        assertFalse(CameraRedirect.shouldRedirect(camera, CameraRedirect.PHOTOS, "android.app.Dialog", false, isCamera))
    }

    @Test fun `system windows don't count as the app before`() {
        val own = "io.github.michaelmassoni.tessera.gallery"
        assertFalse(CameraRedirect.tracks("com.android.systemui", own))
        assertFalse(CameraRedirect.tracks(own, own))
        assertFalse(CameraRedirect.tracks("com.google.android.inputmethod.latin", own))
        assertTrue(CameraRedirect.tracks(camera, own))
    }
}
