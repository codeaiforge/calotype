// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
plugins {
    alias(libs.plugins.calotype.fsd.slice)
}

dependencies {
    implementation(project(":widgets:exposure-readout"))
    implementation(project(":widgets:frame-meter"))
    implementation(project(":widgets:lens-switcher"))
    implementation(project(":widgets:mode-strip"))
    implementation(project(":widgets:shutter-bar"))
    implementation(project(":widgets:processing-card"))
    implementation(project(":widgets:night-countdown"))
    implementation(project(":widgets:portrait-blur"))
    implementation(project(":features:capture-photo"))
    implementation(project(":features:switch-lens"))
    implementation(project(":features:toggle-overlays"))
    implementation(project(":features:manual-exposure"))
    implementation(project(":features:manage-storage"))
    implementation(project(":features:grant-permissions"))
    implementation(project(":entities:camera-session"))
    implementation(project(":entities:lens"))
    implementation(project(":entities:overlay-settings"))
    implementation(project(":entities:burst"))
    implementation(project(":entities:photo"))
    implementation(project(":shared:camera"))
    implementation(project(":shared:gl"))
    implementation(project(":shared:lib"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
}
