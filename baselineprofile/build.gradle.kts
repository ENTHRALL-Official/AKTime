plugins {
    alias(libs.plugins.test)
    alias(libs.plugins.baseline)
}
android {
    namespace = "ru.aktime.baselineprofile"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    targetProjectPath = ":app"
    defaultConfig {
        minSdk = 28
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
baselineProfile { useConnectedDevices = true }
dependencies {
    implementation(libs.benchmark)
    implementation(libs.uiauto)
    implementation(libs.androidtest)
    implementation(libs.runner)
}
