// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
plugins {
    alias(libs.plugins.calotype.jvm.library)
}

dependencies {
    testImplementation(libs.konsist)
    testImplementation(libs.junit4)
}

tasks.test {
    // Konsist reads the sources of every module; rerun whenever any of them changes.
    inputs.files(
        fileTree(rootDir) {
            include("**/src/**/*.kt")
            exclude("**/build/**")
        }
    )
}
