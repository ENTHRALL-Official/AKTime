plugins { id("aktime.android.feature") }
dependencies { implementation(project(":core:files")) }
android { sourceSets.getByName("test").kotlin.srcDir(rootProject.file("core/files/src/featureTest/kotlin")) }
