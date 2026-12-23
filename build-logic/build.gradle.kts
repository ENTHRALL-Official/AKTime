plugins { `kotlin-dsl` }
dependencies { compileOnly(libs.agp); implementation(libs.asm) }
gradlePlugin {
    plugins {
        listOf("Library", "Compose", "Feature").forEach { type ->
            register(type) {
                id = "aktime.android.${type.lowercase()}"
                implementationClass = "Ak$type"
            }
        }
    }
}
