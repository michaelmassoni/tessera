plugins {
    alias(libs.plugins.tessera.android.application)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "io.github.michaelmassoni.tessera.journal"

    defaultConfig {
        applicationId = "io.github.michaelmassoni.tessera.journal"
        versionCode = 3
        versionName = "0.2.0"
    }
}

dependencies {
    implementation(libs.kotlinx.serialization.json)
}
