plugins {
    alias(libs.plugins.tessera.android.application)
}

android {
    namespace = "io.github.michaelmassoni.tessera.messages"

    defaultConfig {
        applicationId = "io.github.michaelmassoni.tessera.messages"
        versionCode = 31
        versionName = "1.5.1"
    }
}

dependencies {
    implementation(libs.coil.compose)
    implementation(libs.coil.video)
}
