import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.compose)
}

val releaseVersion = Properties().apply {
    rootProject.file("version.properties").inputStream().use { load(it) }
}

android {
    namespace = "com.vdustr.kura"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.vdustr.kura"
        minSdk = 26
        targetSdk = 35
        versionCode = releaseVersion.getProperty("versionCode").toInt()
        versionName = releaseVersion.getProperty("versionName")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    kotlinOptions {
        jvmTarget = "21"
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    androidTestImplementation("androidx.test:runner:1.6.1")
    implementation(project(":core:model"))
    implementation(project(":core:media-resolver"))
    implementation(project(":core:network"))
    implementation(project(":core:prefetch"))
    implementation(project(":core:database"))
    implementation(project(":core:download"))
    implementation(project(":source:api"))
    implementation(project(":source:ptt"))
    implementation(project(":source:jkf"))
    implementation(project(":source:dcard"))
    implementation(project(":source:everia"))
    implementation(project(":source:buondua"))
    implementation(project(":source:v2ph"))
    implementation(project(":source:cosplaytele"))
    implementation(project(":source:fourkhd"))
    implementation(project(":source:misskon"))
    implementation(project(":source:elitebabes"))
    implementation(project(":source:pornpics"))
    implementation(project(":feature:feed"))
    implementation(project(":feature:reader"))
    implementation(project(":feature:vault"))

    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.material3)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.telephoto.zoomable.coil3)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
