// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.settings.ui

/** The ultra-wide calibration row (Figma node 6:198): shown only when the phone has one. */
data class LensRow(val calibrated: Boolean) {
    val detail: String get() = if (calibrated) "Calibrated: ultra-wide photos are straightened" else "Photograph a checkerboard once"
    val action: String get() = if (calibrated) "Recalibrate" else "Start"
}
