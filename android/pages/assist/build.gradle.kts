// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
plugins {
    alias(libs.plugins.calotype.fsd.slice)
}

dependencies {
    implementation(project(":features:describe-scene"))
    implementation(project(":features:capture-photo"))
    implementation(project(":entities:photo"))
    implementation(project(":entities:processing-record"))
    implementation(project(":shared:a11y"))
    implementation(project(":shared:camera"))
    implementation(project(":shared:config"))
    implementation(project(":shared:gl"))
    implementation(libs.androidx.lifecycle.runtime.compose)
}
