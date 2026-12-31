plugins {
    alias(libs.plugins.tessera.android.application)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "io.github.michaelmassoni.tessera.authenticator"

    defaultConfig {
        applicationId = "io.github.michaelmassoni.tessera.authenticator"
        versionCode = 10
        versionName = "1.1.2"
    }
}

dependencies {
    implementation(libs.kotlinx.serialization.json)
    // Scanning and drawing QR codes (CameraX and ZXing; docs/decisions.md).
    implementation(project(":core:barcode"))
}
