// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
plugins {
    alias(libs.plugins.calotype.fsd.slice)
}

dependencies {
    // NightState (features/capture-photo) is what the countdown shows.
    api(project(":features:capture-photo"))
    // The plan in NightState is the core's BurstExposurePlan.
    implementation(project(":shared:native"))
}
