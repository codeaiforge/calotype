// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
plugins {
    alias(libs.plugins.calotype.fsd.slice)
}

dependencies {
    implementation(project(":features:manage-storage"))
    implementation(project(":features:grant-permissions"))
    implementation(project(":entities:consent"))
    implementation(project(":shared:config"))
}
