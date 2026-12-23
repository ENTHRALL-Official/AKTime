pluginManagement {
    includeBuild("build-logic")
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io") { content { includeGroup("cz.adaptech.tesseract4android") } }
    }
}
rootProject.name = "AKTime"
include(":app", ":baselineprofile")
listOf("core", "feature").forEach { group ->
    file(group).listFiles().orEmpty().filter { it.resolve("build.gradle.kts").isFile }
        .sortedBy { it.name }.forEach { include(":$group:${it.name}") }
}
