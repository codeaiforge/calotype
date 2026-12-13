// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
plugins {
    alias(libs.plugins.calotype.android.application)
}

android {
    // LiteRT finds the MediaTek NPU dispatch by listing the app's native library folder, which
    // holds files only when native libraries are extracted on install (ADR-0027).
    packaging.jniLibs.useLegacyPackaging = true
}

dependencies {
    implementation(project(":pages:viewfinder"))
    implementation(project(":pages:review"))
    implementation(project(":pages:viewer"))
    implementation(project(":pages:gallery"))
    implementation(project(":pages:trash"))
    implementation(project(":pages:storage"))
    implementation(project(":pages:settings"))
    implementation(project(":pages:onboarding"))
    implementation(project(":pages:legal"))
    implementation(project(":pages:calibration"))
    implementation(project(":pages:redevelop"))
    implementation(project(":pages:assist"))
    implementation(project(":pages:hardware"))
    implementation(project(":pages:help"))
    implementation(project(":features:describe-scene"))
    implementation(project(":shared:config"))
    implementation(project(":shared:ui"))
    implementation(project(":shared:camera"))
    implementation(project(":shared:hardware"))
    implementation(project(":shared:lib"))
    implementation(libs.androidx.core.ktx)
    implementation(project(":entities:photo"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
}
