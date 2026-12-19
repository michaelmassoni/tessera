plugins {
    alias(libs.plugins.tessera.android.application)
}

android {
    namespace = "io.github.michaelmassoni.tessera.messages"

    defaultConfig {
        applicationId = "io.github.michaelmassoni.tessera.messages"
        versionCode = 27
        versionName = "1.2.1"
    }
}

dependencies {
    implementation(libs.coil.compose)
    implementation(libs.coil.video)
}
