plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.ksp)
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

dependencies {
    implementation(project(":core"))
    implementation(project(":api"))
    implementation(project(":pdf"))
    implementation(libs.coroutines.android)
    implementation(libs.android.core)
    implementation(libs.room)
    ksp(libs.room.compiler)
}
