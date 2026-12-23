plugins { id("aktime.android.feature") }
dependencies { implementation(project(":core:guide")) }


android {
    testOptions {
        screenshotTests.create("screenshotTest") {
            engineVersion = "0.0.1-alpha18"
            targetVariants.add("debug")
            dependencies {
                implementation(libs.shottooling)
                implementation(libs.shotapi)
            }
        }
    }
}
