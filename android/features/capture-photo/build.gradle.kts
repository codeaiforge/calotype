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
    implementation(project(":entities:camera-session"))
    implementation(project(":entities:consent"))
    implementation(project(":shared:lib"))
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(project(":entities:lens"))
    implementation(project(":shared:camera"))
    // The gyroscope check for predicted blur (#100).
    implementation(project(":shared:hardware"))
    implementation(project(":shared:c2pa"))
    implementation(project(":shared:native"))
    implementation(project(":shared:ml"))
    implementation(project(":shared:gl"))
    // Free memory before another shot (ADR-0031).
    implementation(project(":shared:hardware"))
}
