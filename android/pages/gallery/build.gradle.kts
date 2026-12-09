// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
plugins {
    alias(libs.plugins.calotype.fsd.slice)
}

dependencies {
    implementation(project(":features:redevelop-photo"))
    implementation(project(":features:manage-storage"))
    implementation(project(":entities:photo"))
}
