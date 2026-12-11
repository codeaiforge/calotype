// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
plugins {
    alias(libs.plugins.calotype.fsd.slice)
}

dependencies {
    implementation(project(":features:edit-in-another-app"))
    implementation(project(":widgets:compare-slider"))
    implementation(project(":widgets:photo-record"))
    implementation(project(":entities:photo"))
    implementation(project(":entities:processing-record"))
    implementation(project(":shared:gl"))
    implementation(project(":shared:config"))
}
