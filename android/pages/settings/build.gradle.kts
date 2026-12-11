// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
plugins {
    alias(libs.plugins.calotype.fsd.slice)
}

dependencies {
    implementation(project(":features:describe-scene"))
    implementation(project(":entities:burst"))
    implementation(project(":entities:consent"))
    implementation(project(":entities:lens"))
    implementation(project(":shared:camera"))
    implementation(project(":entities:processing-record"))
    implementation(project(":shared:config"))
}
