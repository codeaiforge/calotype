// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
plugins {
    alias(libs.plugins.calotype.fsd.slice)
}

dependencies {
    implementation(project(":widgets:compare-slider"))
    implementation(project(":features:redevelop-photo"))
    implementation(project(":entities:burst"))
    implementation(project(":entities:processing-record"))
}
