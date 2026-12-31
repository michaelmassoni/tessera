package io.github.michaelmassoni.tessera.gallery

import android.content.ComponentName
import android.content.Intent
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.michaelmassoni.tessera.core.settings.InfoSetting
import io.github.michaelmassoni.tessera.core.settings.LauncherIcon
import io.github.michaelmassoni.tessera.core.settings.SettingsCategory
import io.github.michaelmassoni.tessera.core.settings.SettingsGroup
import io.github.michaelmassoni.tessera.core.settings.TesseraSettingsActivity
import io.github.michaelmassoni.tessera.gallery.camera.CameraRedirect
import io.github.michaelmassoni.tessera.gallery.camera.CameraThumbnailService
import io.github.michaelmassoni.tessera.gallery.camera.PhotosState
import io.github.michaelmassoni.tessera.core.design.R as DesignR

class SettingsActivity : TesseraSettingsActivity() {
    override val launcherIcon =
        LauncherIcon.of(
            glyph = R.drawable.ic_launcher_foreground,
            colourBackground = R.color.ic_launcher_background,
            lightBackground = R.color.ic_launcher_light_background,
            lightForeground = R.color.ic_launcher_light_foreground,
            darkBackground = R.color.ic_launcher_dark_background,
            darkForeground = R.color.ic_launcher_dark_foreground,
        )

    @Composable
    override fun categories(): List<SettingsCategory> {
        var on by remember { mutableStateOf(CameraThumbnailService.isOn(this)) }
        var photos by remember { mutableStateOf(CameraThumbnailService.photosState(this)) }
        // Back from Android's settings, where either may have changed.
        LifecycleResumeEffect(Unit) {
            on = CameraThumbnailService.isOn(this@SettingsActivity)
            photos = CameraThumbnailService.photosState(this@SettingsActivity)
            onPauseOrDispose {}
        }
        return listOf(
            SettingsCategory(
                key = "camera",
                title = stringResource(R.string.settings_camera),
                icon = DesignR.drawable.ic_photo_camera,
                summary = stringResource(if (on) R.string.settings_camera_on else R.string.settings_camera_off),
            ) {
                SettingsGroup {
                    InfoSetting(
                        title = stringResource(R.string.camera_redirect),
                        summary = stringResource(if (on) R.string.camera_redirect_on else R.string.camera_redirect_off),
                        onClick = ::openAccessibility,
                    )
                    InfoSetting(
                        title = stringResource(R.string.camera_photos),
                        summary =
                            stringResource(
                                when (photos) {
                                    PhotosState.On -> R.string.camera_photos_on
                                    PhotosState.Paused -> R.string.camera_photos_paused
                                    PhotosState.Disabled -> R.string.camera_photos_disabled
                                    PhotosState.Missing -> R.string.camera_photos_missing
                                },
                            ),
                        onClick = {
                            val _ =
                                runCatching {
                                    startActivity(
                                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${CameraRedirect.PHOTOS}".toUri()),
                                    )
                                }
                        },
                    )
                }
            },
        )
    }

    /** Gallery's page in Android's accessibility settings, else the list. */
    private fun openAccessibility() {
        val service = ComponentName(this, CameraThumbnailService::class.java).flattenToString()
        val _ =
            runCatching {
                startActivity(
                    Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS").putExtra(Intent.EXTRA_COMPONENT_NAME, service),
                )
            }.recoverCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
    }
}
