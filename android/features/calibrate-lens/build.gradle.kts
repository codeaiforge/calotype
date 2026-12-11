// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
plugins {
    alias(libs.plugins.calotype.fsd.slice)
}

dependencies {
    // CalibrationState carries the LensCalibration.
    api(project(":entities:lens"))
    implementation(project(":shared:camera"))
    implementation(project(":shared:native"))
}
