// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
plugins {
    alias(libs.plugins.calotype.fsd.slice)
}

dependencies {
    implementation(project(":features:calibrate-lens"))
    implementation(project(":entities:lens"))
    implementation(project(":shared:camera"))
    implementation(project(":shared:gl"))
    implementation(libs.androidx.lifecycle.runtime.compose)
}
