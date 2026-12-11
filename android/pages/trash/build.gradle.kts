// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
plugins {
    alias(libs.plugins.calotype.fsd.slice)
}

dependencies {
    implementation(project(":entities:photo"))
    implementation(project(":entities:burst"))
    implementation(project(":shared:gl"))
}
