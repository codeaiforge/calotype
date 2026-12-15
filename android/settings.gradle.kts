// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
pluginManagement {
    includeBuild("build-logic")
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    // Lets Gradle download the JDK pinned in gradle/gradle-daemon-jvm.properties.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "calotype"

// FSD layers, top to bottom (docs/architecture/fsd-guide.md). One module per slice.
val layers =
    mapOf(
        "pages" to listOf("viewfinder", "review", "viewer", "gallery", "trash", "storage", "settings", "onboarding", "legal", "calibration", "redevelop", "assist", "hardware", "help"),
        "widgets" to listOf("shutter-bar", "lens-switcher", "mode-strip", "exposure-readout", "frame-meter", "processing-card", "photo-record", "compare-slider", "night-countdown", "portrait-blur"),
        "features" to listOf("capture-photo", "switch-lens", "toggle-overlays", "manual-exposure", "redevelop-photo", "calibrate-lens", "share-with-credentials", "edit-in-another-app", "describe-scene", "manage-storage", "grant-permissions"),
        "entities" to listOf("photo", "burst", "lens", "camera-session", "processing-record", "overlay-settings", "consent"),
        "shared" to listOf("ui", "camera", "gl", "native", "ml", "storage", "c2pa", "a11y", "lib", "config", "hardware"),
    )

include(":app")
layers.forEach { (layer, slices) -> slices.forEach { include(":$layer:$it") } }
include(":konsist")
