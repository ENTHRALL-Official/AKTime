plugins {
    id("aktime.android.library")
}
dependencies {
    implementation(project(":core:model"))
    implementation(libs.okhttp)
    implementation(libs.jsoup)
}
