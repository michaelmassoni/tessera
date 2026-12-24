plugins {
    alias(libs.plugins.tessera.android.library)
    alias(libs.plugins.tessera.compose)
}

android {
    namespace = "io.github.michaelmassoni.tessera.core.dav"
    // A pretend server and system database, for the sync tests of the apps that use this module.
    testFixtures.enable = true
}

dependencies {
    api(project(":core:design"))
    implementation(project(":core:settings"))
    implementation(libs.androidx.core.ktx)
    // WebDAV needs PROPFIND, REPORT, MKCALENDAR and PROPPATCH, which HttpURLConnection refuses.
    api(libs.okhttp)
    implementation(libs.work.runtime)
    testImplementation(libs.okhttp.mockwebserver)
    testFixturesApi(libs.okhttp.mockwebserver)
    testFixturesImplementation(libs.junit)
    testFixturesImplementation(libs.robolectric)
}
