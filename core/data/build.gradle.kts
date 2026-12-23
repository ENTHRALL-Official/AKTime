plugins {
    id("aktime.android.library")
    alias(libs.plugins.ksp)
}
dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:model"))
    implementation(project(":core:network"))
    implementation(project(":core:preferences"))
    implementation(libs.room)
    implementation(libs.work)
    ksp(libs.roomcompiler)
    androidTestImplementation(libs.androidtest)
    androidTestImplementation(libs.runner)
    testImplementation(libs.robo)
    testImplementation(libs.androidtest)
}
ksp { arg("room.schemaLocation", "$projectDir/schemas") }
