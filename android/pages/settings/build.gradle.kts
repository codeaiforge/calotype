// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
plugins {
    alias(libs.plugins.calotype.fsd.slice)
}

dependencies {
    implementation(project(":features:toggle-overlays"))
    implementation(project(":features:manage-storage"))
    implementation(project(":entities:consent"))
    implementation(project(":entities:overlay-settings"))
}
