plugins {
    id("aktime.android.library")
}
dependencies {
    implementation(project(":core:model"))
    api(libs.preferences)
    testImplementation(libs.robo)
    testImplementation(libs.androidtest)
}
