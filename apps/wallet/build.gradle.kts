plugins {
    alias(libs.plugins.tessera.android.application)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "io.github.michaelmassoni.tessera.wallet"

    defaultConfig {
        applicationId = "io.github.michaelmassoni.tessera.wallet"
        versionCode = 7
        versionName = "1.1.0"
    }
}

dependencies {
    implementation(libs.kotlinx.serialization.json)
    // Scanning and drawing barcodes (CameraX and ZXing; docs/decisions.md).
    implementation(project(":core:barcode"))
}
