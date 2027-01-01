pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // One small library used inside Google's watch face validator lives here
        maven("https://jitpack.io") { content { includeGroup("com.github.xgouchet") } }
    }
}
rootProject.name = "Stylise"
include(":phone", ":wear")
