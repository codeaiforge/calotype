// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
plugins {
    alias(libs.plugins.calotype.fsd.slice)
}

dependencies {
    implementation(project(":entities:photo"))
    implementation(project(":entities:burst"))
    implementation(project(":entities:processing-record"))
    implementation(project(":entities:consent"))
    implementation(project(":shared:lib"))
    implementation(project(":shared:c2pa"))
    implementation(project(":shared:native"))
    // FileProvider: the shared copies live in the app's cache.
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.heifwriter)
}
