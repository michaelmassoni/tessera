plugins {
    alias(libs.plugins.tessera.android.library)
    alias(libs.plugins.tessera.compose)
}

android {
    namespace = "io.github.michaelmassoni.tessera.core.player"
}

// The player UI Music and Podcasts share: the full-player sheet, the output row, smooth progress.
dependencies {
    api(project(":core:design"))
    implementation(libs.androidx.activity.compose)
}
