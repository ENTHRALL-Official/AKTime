import com.android.build.api.dsl.LibraryExtension
import com.android.build.api.dsl.ApplicationExtension
import org.gradle.api.*
import org.gradle.api.artifacts.*
import org.gradle.kotlin.dsl.*

private fun Project.lib(name: String) = extensions.getByType<VersionCatalogsExtension>()
    .named("libs").findLibrary(name).get()
private fun Project.addAll(config: String, names: String) {
    names.split(" ").forEach { dependencies.add(config, lib(it)) }
}

class AkLibrary : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("com.android.library")
        pluginManager.apply("org.jetbrains.kotlin.plugin.serialization")
        val pkg = "ru.aktime" + path.replace(':', '.')
        extensions.configure<LibraryExtension> {
            namespace = pkg
            compileSdk { version = release(37) { minorApiLevel = 1 } }
            defaultConfig {
                minSdk = 26
                testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
            }
            compileOptions {
                sourceCompatibility = JavaVersion.VERSION_17
                targetCompatibility = JavaVersion.VERSION_17
                isCoreLibraryDesugaringEnabled = true
            }
            testOptions.unitTests.isIncludeAndroidResources = true
        }
        addAll("coreLibraryDesugaring", "desugar")
        addAll("implementation", "coroutines json datetime")
        addAll("testImplementation", "junit cortest")
    }
}

class AkCompose : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("org.jetbrains.kotlin.plugin.compose")
        pluginManager.withPlugin("com.android.library") {
            extensions.configure<LibraryExtension> { buildFeatures.compose = true }
        }
        pluginManager.withPlugin("com.android.application") {
            extensions.configure<ApplicationExtension> { buildFeatures.compose = true }
        }
        dependencies.add("implementation", dependencies.platform(lib("bom")))
        addAll("implementation", "ui foundation material preview activity lifecycle vm koin koinui koinnav nav navui")
        addAll("debugImplementation", "tooling testmanifest")
        addAll("testImplementation", "uitest robo androidtest")
    }
}

class AkFeature : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("aktime.android.library")
        pluginManager.apply("aktime.android.compose")
        listOf("common", "model", "preferences", "navigation", "designsystem").forEach {
            dependencies.add("implementation", project(":core:$it"))
        }
        configurations.configureEach {
            dependencies.withType<ProjectDependency>().configureEach {
                require(path == target.path || !path.startsWith(":feature:")) { "Feature-to-feature dependency: $path" }
            }
        }
    }
}
