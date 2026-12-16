plugins {
    alias(libs.plugins.tessera.android.application)
    alias(libs.plugins.tessera.android.native)
}

android {
    namespace = "io.github.michaelmassoni.tessera.recorder"

    defaultConfig {
        applicationId = "io.github.michaelmassoni.tessera.recorder"
        versionCode = 11
        versionName = "0.4.0"
    }
}
