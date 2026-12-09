// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
plugins {
    alias(libs.plugins.calotype.fsd.slice)
}

dependencies {
    implementation(project(":widgets:shutter-bar"))
    implementation(project(":features:describe-scene"))
    implementation(project(":features:capture-photo"))
    implementation(project(":entities:photo"))
    implementation(project(":entities:consent"))
}
