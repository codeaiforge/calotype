// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.codeaiforge.camprobe"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.codeaiforge.camprobe"
        minSdk = 31          // Android 12+: max-resolution sensor API; Note 14 5G ships Android 14/15
        targetSdk = 35
        versionCode = 1
        versionName = "0.1"
    }

    buildTypes {
        release { isMinifyEnabled = false }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
}
