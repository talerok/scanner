plugins { alias(libs.plugins.android.library) }

android { defaultConfig { consumerProguardFiles("consumer-rules.pro") } }

dependencies {
    implementation(project(":core"))
    api(project(":imaging"))
    implementation(project(":api"))
    implementation(libs.onnx)
    implementation(libs.litert.core)
    implementation(libs.litert.gpu)
}
