// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
    // Declaring the Compose compiler (a KGP plugin) at the top level aligns AGP 9's
    // built-in Kotlin to the same version.
    alias(libs.plugins.compose.compiler) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}