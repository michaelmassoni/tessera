plugins {
    alias(libs.plugins.tessera.android.application)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "io.github.michaelmassoni.tessera.authenticator"

    defaultConfig {
        applicationId = "io.github.michaelmassoni.tessera.authenticator"
        versionCode = 1
        versionName = "0.1.0"
    }
}

dependencies {
    implementation(libs.kotlinx.serialization.json)
    // Scanning QR codes: CameraX's Compose viewfinder and ZXing (pure Java, Apache-2.0) to read
    // them and draw an account's QR code (docs/decisions.md).
    implementation(libs.camera.core)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.compose)
    implementation(libs.zxing.core)
}
