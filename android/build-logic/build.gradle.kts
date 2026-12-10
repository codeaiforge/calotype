// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
plugins {
    `kotlin-dsl`
}

dependencies {
    implementation(libs.android.gradlePlugin)
    implementation(libs.kotlin.gradlePlugin)
    implementation(libs.compose.compiler.gradlePlugin)
    implementation(libs.detekt.gradlePlugin)
    implementation(libs.ktlint.gradlePlugin)
    implementation(libs.roborazzi.gradlePlugin)
    implementation(libs.aboutlibraries.gradlePlugin)
}

gradlePlugin {
    plugins {
        register("androidApplication") {
            id = "calotype.android.application"
            implementationClass = "AndroidApplicationConventionPlugin"
        }
        register("fsdSlice") {
            id = "calotype.fsd.slice"
            implementationClass = "FsdSliceConventionPlugin"
        }
        register("jvmLibrary") {
            id = "calotype.jvm.library"
            implementationClass = "JvmLibraryConventionPlugin"
        }
    }
}
