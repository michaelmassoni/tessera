plugins {
    alias(libs.plugins.tessera.android.application)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "io.github.michaelmassoni.tessera.health"

    defaultConfig {
        applicationId = "io.github.michaelmassoni.tessera.health"
        versionCode = 8
        versionName = "1.4.0"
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
}
