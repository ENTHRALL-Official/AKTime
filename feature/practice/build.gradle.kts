plugins { id("aktime.android.feature") }
dependencies {
    implementation(project(":core:files"))
    implementation(project(":core:guide"))
}
android { sourceSets.getByName("test").kotlin.srcDir(rootProject.file("core/files/src/featureTest/kotlin")) }
