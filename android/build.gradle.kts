buildscript {
    dependencies {
        // The Android plugin compiles Kotlin itself; this replaces the older Kotlin version it brings.
        classpath(libs.kotlin.gradle.plugin)
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}
