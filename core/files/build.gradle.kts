plugins {
    id("aktime.android.library")
    id("aktime.android.compose")
}
android { defaultConfig { consumerProguardFiles("consumer-rules.pro") } }
// Use the exact published Java bindings without packaging native code for every ABI.
val recognitionAars by configurations.creating { isTransitive = false }
val bindings by tasks.registering(RecognitionBindings::class) {
    archives.from(recognitionAars)
    output.set(layout.buildDirectory.file("recognition/bindings.jar"))
}

dependencies {
    implementation(project(":core:designsystem"))
    recognitionAars(libs.tess) { artifact { type="aar"; extension="aar" } }
    recognitionAars(libs.vosk) { artifact { type="aar"; extension="aar" } }
    recognitionAars(libs.jna) { artifact { type="aar"; extension="aar" } }
    implementation(files(bindings.flatMap { it.output }))
    implementation(libs.okhttp)
    implementation(libs.jsoup)
    androidTestImplementation(libs.androidtest)
    androidTestImplementation(libs.runner)
}

// Explicit local test asset only. No speech archive is included in debug/release.
providers.gradleProperty("aktimeVoiceFixtures").orNull?.let { fixturePath ->
    android.sourceSets.getByName("androidTest").assets.srcDir(file(fixturePath))
}

// Instrumentation exercises the same compressed ABI slices as HTTPS downloads.
abstract class RecognitionFixtures : DefaultTask() {
    @get:InputFiles @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val inputsAar: ConfigurableFileCollection
    @get:OutputDirectory abstract val folder: DirectoryProperty

    @TaskAction fun stage() {
        val dest = folder.get().asFile
        dest.mkdirs()
        inputsAar.files.forEach { it.copyTo(dest.resolve(it.name),overwrite=true) }
    }
}
androidComponents.onVariants { variant ->
    variant.androidTest?.sources?.assets?.let { assets ->
        val fixture = tasks.register<RecognitionFixtures>("stageRecognition" + variant.name.replaceFirstChar { it.uppercase() }) {
            inputsAar.from(recognitionAars)
        }
        assets.addGeneratedSourceDirectory(fixture, RecognitionFixtures::folder)
    }
}
