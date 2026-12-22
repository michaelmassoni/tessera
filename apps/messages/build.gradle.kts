plugins {
    alias(libs.plugins.tessera.android.application)
}

android {
    namespace = "io.github.michaelmassoni.tessera.messages"

    defaultConfig {
        applicationId = "io.github.michaelmassoni.tessera.messages"
        versionCode = 37
        versionName = "1.7.1"
    }
}

dependencies {
    implementation(libs.coil.compose)
    implementation(libs.coil.video)
}
