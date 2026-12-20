package tessera.buildlogic

import com.android.build.api.dsl.ApplicationExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure

/**
 * An app whose native libraries ship for 64-bit devices only: arm64 phones, and x86_64 for the
 * emulator (Recorder's whisper.cpp, Health's MapLibre; docs/decisions.md, 2026-12-21). Each
 * 32-bit copy would add as much again to the APK for the few 32-bit phones on Android 12 or later.
 * Apply after `tessera.android.application`.
 */
class AndroidAbi64ConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) =
        with(target) {
            extensions.configure<ApplicationExtension> {
                defaultConfig {
                    ndk { abiFilters += setOf("arm64-v8a", "x86_64") }
                }
            }
        }
}
