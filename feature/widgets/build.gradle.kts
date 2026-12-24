plugins { id("aktime.android.feature") }

dependencies {
    implementation(libs.work)
    constraints { implementation(libs.room) }
}
