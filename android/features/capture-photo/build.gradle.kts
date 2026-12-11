// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
plugins {
    alias(libs.plugins.calotype.fsd.slice)
}

dependencies {
    // CaptureStatus.Saved carries the Photo.
    api(project(":entities:photo"))
    // rememberCapturePhoto takes the CaptureMode.
    api(project(":entities:processing-record"))
    implementation(project(":entities:burst"))
    implementation(project(":entities:lens"))
    implementation(project(":shared:camera"))
    implementation(project(":shared:c2pa"))
    implementation(project(":shared:native"))
    implementation(project(":shared:ml"))
    implementation(project(":shared:gl"))
}
