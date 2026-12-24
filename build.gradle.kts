plugins {
    alias(libs.plugins.android.app) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.jvm) apply false
    alias(libs.plugins.compose) apply false
    alias(libs.plugins.ksp) apply false
}

subprojects {
    pluginManager.withPlugin("com.android.library") {
        extensions.configure<com.android.build.api.dsl.LibraryExtension> {
            namespace = "dev.scanner." + project.path.drop(1).replace(':', '.')
            compileSdk { version = release(37) { minorApiLevel = 1 } }
            defaultConfig { minSdk = 29 }
            compileOptions {
                sourceCompatibility = JavaVersion.VERSION_17
                targetCompatibility = JavaVersion.VERSION_17
            }
        }
    }
}

// Validate direct project dependencies without resolving external artifacts.
val allowedModules = mapOf(
    ":core" to emptySet(),
    ":pdf" to emptySet(),
    ":api" to setOf(":core"),
    ":imaging" to setOf(":core"),
    ":engine" to setOf(":api", ":core", ":imaging"),
    ":data" to setOf(":api", ":core", ":pdf"),
    ":ui" to setOf(":core"),
    ":feature:editor" to setOf(":api", ":core", ":ui"),
    ":feature:library" to setOf(":api", ":core", ":ui"),
    ":feature:capture" to setOf(":core", ":ui"),
)

val checkArchitecture by tasks.registering {
    group = "verification"
    description = "Check direct module boundaries, including dependencies added by plugins."
    doLast {
        allowedModules.forEach { (module, allowed) ->
            val linked = project(module).configurations
                .filter { it.name in setOf("api", "implementation", "compileOnly", "runtimeOnly") }
                .flatMap { it.dependencies.withType<ProjectDependency>() }
                .map { it.path }
                .toSet()
            check((linked - allowed).isEmpty()) { "Unexpected project dependencies of $module: ${linked - allowed}" }
        }
    }
}

tasks.register("verifyScanner") {
    group = "verification"
    description = "Run local architecture checks, JVM tests, Android lint and build both debug APKs."
    dependsOn(checkArchitecture, ":imaging:test", ":feature:capture:testDebugUnitTest",
        ":feature:editor:testDebugUnitTest", ":app:lintDebug", ":app:assembleDebug", ":app:assembleDebugAndroidTest")
}

val formatter by configurations.creating {
    isCanBeConsumed = false
    isTransitive = false
}
dependencies { formatter("com.facebook:ktfmt:0.64:with-dependencies@jar") }

val kotlinFiles = fileTree(rootDir) {
    include("**/src/**/*.kt")
    exclude("**/build/**", ".gradle/**")
}
listOf("formatKotlin", "checkKotlinFormat").forEach { taskName ->
    tasks.register<JavaExec>(taskName) {
        group = if (taskName == "formatKotlin") "formatting" else "verification"
        classpath = formatter
        mainClass.set("com.facebook.ktfmt.cli.Main")
        args("--kotlinlang-style")
        if (taskName == "checkKotlinFormat") args("--dry-run", "--set-exit-if-changed")
        args(kotlinFiles.files.sorted().map { it.absolutePath })
    }
}
tasks.named("verifyScanner") { dependsOn("checkKotlinFormat") }
