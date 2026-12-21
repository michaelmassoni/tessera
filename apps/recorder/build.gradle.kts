plugins {
    alias(libs.plugins.tessera.android.application)
    alias(libs.plugins.tessera.android.native)
}

android {
    namespace = "io.github.michaelmassoni.tessera.recorder"

    defaultConfig {
        applicationId = "io.github.michaelmassoni.tessera.recorder"
        versionCode = 13
        versionName = "1.0.1"
    }
}
