plugins {
    alias(libs.plugins.tessera.android.application)
}

android {
    namespace = "io.github.michaelmassoni.tessera.messages"

    defaultConfig {
        applicationId = "io.github.michaelmassoni.tessera.messages"
        versionCode = 28
        versionName = "1.3.0"
    }
}

dependencies {
    implementation(libs.coil.compose)
    implementation(libs.coil.video)
}
