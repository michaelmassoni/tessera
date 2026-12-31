plugins {
    alias(libs.plugins.tessera.android.application)
}

android {
    namespace = "io.github.michaelmassoni.tessera.contacts"

    defaultConfig {
        applicationId = "io.github.michaelmassoni.tessera.contacts"
        versionCode = 29
        versionName = "1.1.4"
    }
}

dependencies {
    implementation(project(":core:dav"))
    implementation(libs.work.runtime)
    implementation(project(":core:barcode"))
    testImplementation(testFixtures(project(":core:dav")))
}
