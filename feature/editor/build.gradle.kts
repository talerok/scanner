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
    implementation(project(":api"))
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
}
