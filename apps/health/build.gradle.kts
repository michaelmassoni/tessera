plugins {
    alias(libs.plugins.tessera.android.application)
    alias(libs.plugins.tessera.android.abi64)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "io.github.michaelmassoni.tessera.health"

    defaultConfig {
        applicationId = "io.github.michaelmassoni.tessera.health"
        versionCode = 22
        versionName = "1.13.1"
    }
}

dependencies {
    implementation(libs.kotlinx.serialization.json)
    // Health Connect: Android's on-device health store (docs/health.md).
    implementation(libs.health.connect.client)
    // The phone's step counter is read every 15 minutes.
    implementation(libs.work.runtime)
    // The home screen widget (docs/health.md, Widget).
    implementation(libs.glance.appwidget)
    implementation(libs.glance.material3)
    // The map on a walk, run, ride or hike (docs/health.md, Routes).
    implementation(libs.maplibre)
}
