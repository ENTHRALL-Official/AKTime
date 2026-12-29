plugins {
    id("aktime.android.library")
}

dependencies {
    listOf("model", "common", "preferences", "navigation", "guide", "files", "study").forEach {
        implementation(project(":core:$it"))
    }
    implementation(libs.okhttp)
    testImplementation(platform(libs.bom))
    testImplementation(libs.ui)
}
