pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "Scanner"
include(
    ":app", ":core", ":api", ":data", ":engine", ":imaging", ":pdf",
    ":ui", ":feature:editor", ":feature:library", ":feature:capture",
)
