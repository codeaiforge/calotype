// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
plugins {
    alias(libs.plugins.calotype.fsd.slice)
}

dependencies {
    implementation(project(":widgets:compare-slider"))
    implementation(project(":widgets:photo-record"))
    implementation(project(":features:share-with-credentials"))
    implementation(project(":entities:photo"))
    implementation(project(":entities:processing-record"))
}
