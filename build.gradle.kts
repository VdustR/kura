plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.spotless)
}

spotless {
    kotlin {
        target("**/*.kt")
        targetExclude("**/build/**/*.kt", ".gradle/**/*.kt")
        ktlint("1.5.0")
    }
    kotlinGradle {
        target("**/*.kts")
        targetExclude("**/build/**/*.kts", ".gradle/**/*.kts")
        ktlint("1.5.0")
    }
}
