plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.compose)
}

android { buildFeatures { compose = true } }

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.bundles.compose)
    implementation(project(":core"))
    implementation(project(":ui"))
    implementation(libs.bundles.camera)
    testImplementation(libs.junit)
}
