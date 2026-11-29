plugins {
    alias(libs.plugins.tessera.android.library)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "io.github.michaelmassoni.tessera.core.testing"
    buildFeatures.compose = true
}

// Test-only helpers every Compose module's unit tests use (never part of an app): the preview
// tester that adds accessibility checks to the screenshot tests.
dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui.test.junit4)
    implementation(libs.roborazzi)
    implementation(libs.roborazzi.compose)
    implementation(libs.roborazzi.junit.rule)
    implementation(libs.roborazzi.compose.preview.scanner.support)
    implementation(libs.roborazzi.accessibility.check)
    implementation(libs.composable.preview.scanner)
}
