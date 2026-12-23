plugins {
    id("aktime.android.library")
    id("aktime.android.compose")
}
dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:common"))
    implementation(project(":core:preferences"))
    implementation(project(":core:designsystem"))
}
