plugins {
    alias(libs.plugins.tessera.android.library)
    alias(libs.plugins.tessera.compose)
}

android {
    namespace = "io.github.michaelmassoni.tessera.core.barcode"
}

// Scanning and drawing barcodes (docs/decisions.md, 2026-11-29): Authenticator, Wallet and
// Contacts. CameraX's Compose viewfinder for the camera and ZXing (pure Java, Apache-2.0) to read
// and draw the codes. No Play Services.
dependencies {
    api(project(":core:design"))
    api(libs.zxing.core)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.camera.core)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.compose)
}
