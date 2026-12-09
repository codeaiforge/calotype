// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
plugins {
    alias(libs.plugins.calotype.fsd.slice)
}

dependencies {
    implementation(project(":shared:camera"))
    implementation(project(":shared:native"))
    implementation(project(":shared:storage"))
}
