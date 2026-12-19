plugins {
    alias(libs.plugins.tessera.android.application)
}

android {
    namespace = "io.github.michaelmassoni.tessera.messages"

    defaultConfig {
        applicationId = "io.github.michaelmassoni.tessera.messages"
        versionCode = 25
        versionName = "1.1.0"
    }
}

dependencies {
    implementation(libs.coil.compose)
    implementation(libs.coil.video)
}
