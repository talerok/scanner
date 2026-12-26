plugins {
    alias(libs.plugins.android.app)
    alias(libs.plugins.compose)
}

android {
    namespace = "dev.scanner"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "dev.scanner"
        minSdk = 29
        targetSdk = 37
        versionCode = 10
        versionName = "1.7"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildFeatures { compose = true }
    androidResources { noCompress += listOf("onnx", "tflite") }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":api"))
    implementation(project(":engine"))
    implementation(project(":data"))
    implementation(project(":ui"))
    implementation(project(":feature:editor"))
    implementation(project(":feature:library"))
    implementation(project(":feature:capture"))
    implementation(platform(libs.compose.bom))
    implementation(libs.bundles.compose)
    implementation(libs.android.core)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.ui.test)
    debugImplementation(libs.ui.testmanifest)
    androidTestImplementation(libs.android.junit)
    androidTestImplementation(libs.android.runner)
}
