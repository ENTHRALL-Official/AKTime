plugins {
    id("aktime.android.library")
    alias(libs.plugins.ksp)
}
dependencies {
    implementation(libs.room)
    implementation(libs.okhttp)
    implementation(libs.jsoup)
    implementation(libs.work)
    ksp(libs.roomcompiler)
    testImplementation(libs.robo)
    testImplementation(libs.androidtest)
    androidTestImplementation(libs.androidtest)
    androidTestImplementation(libs.runner)
}
ksp { arg("room.schemaLocation", "$projectDir/schemas") }
