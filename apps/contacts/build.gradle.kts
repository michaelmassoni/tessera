plugins {
    alias(libs.plugins.tessera.android.application)
}

android {
    namespace = "io.github.michaelmassoni.tessera.contacts"

    defaultConfig {
        applicationId = "io.github.michaelmassoni.tessera.contacts"
        versionCode = 27
        versionName = "1.1.2"
    }
}

dependencies {
    implementation(project(":core:dav"))
    implementation(libs.work.runtime)
    implementation(project(":core:barcode"))
    testImplementation(testFixtures(project(":core:dav")))
}
