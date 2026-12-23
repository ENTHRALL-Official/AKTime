plugins {
    alias(libs.plugins.app) apply false
    alias(libs.plugins.test) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.baseline) apply false
}
buildscript {
    dependencies {
        classpath(libs.kgp)
        classpath(libs.composeplugin)
        classpath(libs.serializationplugin)
    }
}
