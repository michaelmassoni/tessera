plugins {
    alias(libs.plugins.tessera.android.application)
    alias(libs.plugins.tessera.android.native)
}

android {
    namespace = "io.github.michaelmassoni.tessera.recorder"

    defaultConfig {
        applicationId = "io.github.michaelmassoni.tessera.recorder"
        versionCode = 17
        versionName = "1.1.2"
    }
}
