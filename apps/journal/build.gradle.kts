plugins {
    alias(libs.plugins.tessera.android.application)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "io.github.michaelmassoni.tessera.journal"

    defaultConfig {
        applicationId = "io.github.michaelmassoni.tessera.journal"
        versionCode = 2
        versionName = "0.1.1"
    }
}

dependencies {
    implementation(libs.kotlinx.serialization.json)
}
