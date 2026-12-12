// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
plugins {
    alias(libs.plugins.calotype.fsd.slice)
}

// ADR-0029: the one place that probes what the phone offers. Camera facts come from shared/camera's
// probing (hidden ids included), the core's GPU adapter from shared/native.
dependencies {
    api(project(":shared:camera"))
    implementation(project(":shared:native"))
}
