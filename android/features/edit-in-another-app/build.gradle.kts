// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
plugins {
    alias(libs.plugins.calotype.fsd.slice)
}

dependencies {
    // Drawable.toBitmap for the editors' icons.
    implementation(libs.androidx.core.ktx)
}
