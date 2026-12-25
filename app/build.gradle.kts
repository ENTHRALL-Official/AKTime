plugins {
    alias(libs.plugins.app)
    id("aktime.android.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    alias(libs.plugins.baseline)
}

val features = project(":feature").subprojects.map { it.name }.sorted()
val registry = layout.buildDirectory.dir("generated/aktime")
val generateRegistry = tasks.register("generateRegistry") {
    inputs.property("features", features)
    outputs.dir(registry)
    doLast {
        val references = features.joinToString(",\n") { "    ru.aktime.feature.$it.Feature" }
        registry.get().file("Features.kt").asFile.writeText(
            "package ru.aktime.app\n\ninternal val installed = listOf<ru.aktime.core.navigation.AkFeature>(\n$references\n)\n"
        )
    }
}

android {
    namespace = "ru.aktime.app"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "ru.aktime.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 16
        versionName = "1.1.4"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    packaging.jniLibs.useLegacyPackaging = true
    buildTypes.getByName("release") {
        isMinifyEnabled = true
        isShrinkResources = true
        proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
    sourceSets.getByName("main").kotlin.srcDir(registry.get().asFile)
    tasks.named("preBuild") { dependsOn(generateRegistry) }
    testOptions.unitTests.isIncludeAndroidResources = true
}
dependencies {
    features.forEach { implementation(project(":feature:$it")) }
    rootProject.project(":core").subprojects.forEach { implementation(project(it.path)) }
    coreLibraryDesugaring(libs.desugar)
    implementation(libs.suite)
    implementation(libs.navvm)
    implementation(libs.work)
    implementation(libs.preferences)
    implementation(libs.json)
    implementation(libs.profile)
    implementation(libs.datetime)
    implementation(libs.coroutines)
    implementation(libs.okhttp)
    baselineProfile(project(":baselineprofile"))
    testImplementation(libs.junit)
    androidTestImplementation(libs.runner)
    androidTestImplementation(libs.androidtest)
    androidTestImplementation(platform(libs.bom))
    androidTestImplementation(libs.uitest)
}
