// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
plugins {
    alias(libs.plugins.calotype.fsd.slice)
}

dependencies {
    // RedevelopJob carries the KeptBurst.
    api(project(":entities:burst"))
    implementation(project(":entities:camera-session"))
    implementation(project(":entities:lens"))
    implementation(project(":entities:photo"))
    implementation(project(":entities:processing-record"))
    implementation(project(":shared:c2pa"))
    implementation(project(":shared:lib"))
    implementation(project(":shared:native"))
    implementation(project(":shared:ml"))
}
