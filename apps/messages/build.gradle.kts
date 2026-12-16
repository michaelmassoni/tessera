plugins {
    alias(libs.plugins.tessera.android.application)
}

android {
    namespace = "io.github.michaelmassoni.tessera.messages"

    defaultConfig {
        applicationId = "io.github.michaelmassoni.tessera.messages"
        versionCode = 24
        versionName = "1.0.0"
    }
}

dependencies {
    implementation(libs.coil.compose)
}
