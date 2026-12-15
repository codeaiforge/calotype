// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
plugins {
    alias(libs.plugins.calotype.fsd.slice)
}

dependencies {
    // The f-number stops of the blur.
    implementation(project(":entities:camera-session"))
}
