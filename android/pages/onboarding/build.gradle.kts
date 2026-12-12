// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
plugins {
    alias(libs.plugins.calotype.fsd.slice)
}

dependencies {
    implementation(project(":features:grant-permissions"))
    implementation(project(":shared:camera"))
    implementation(project(":shared:config"))
    implementation(project(":shared:hardware"))
    implementation(libs.androidx.lifecycle.runtime.compose)
}
