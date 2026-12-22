plugins {
    alias(libs.plugins.tessera.android.application)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "io.github.michaelmassoni.tessera.notes"

    defaultConfig {
        applicationId = "io.github.michaelmassoni.tessera.notes"
        versionCode = 25
        versionName = "1.2.0"
    }
}

dependencies {
    implementation(project(":core:dav"))
    implementation(libs.kotlinx.serialization.json)
    // Glance brings WorkManager 2.7 with Room 2.2, whose database R8 strips: release builds crashed
    // on start (0.2.0, 0.2.1). The current WorkManager has the keep rules.
    implementation(libs.work.runtime)
    implementation(libs.glance.appwidget)
    implementation(libs.glance.material3)

    testImplementation(testFixtures(project(":core:dav")))
}
