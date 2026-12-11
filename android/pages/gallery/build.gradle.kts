// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
plugins {
    alias(libs.plugins.calotype.fsd.slice)
}

dependencies {
    implementation(project(":features:share-with-credentials"))
    implementation(project(":features:redevelop-photo"))
    implementation(project(":entities:burst"))
    implementation(project(":entities:photo"))
    implementation(project(":entities:processing-record"))
    implementation(project(":shared:native"))
    implementation(project(":shared:gl"))
    implementation(libs.androidx.activity.compose)
}
