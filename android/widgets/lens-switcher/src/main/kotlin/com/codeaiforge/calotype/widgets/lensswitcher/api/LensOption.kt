// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.widgets.lensswitcher.api

import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToInt

private const val TENTHS = 10

/**
 * One lens in the switcher: "0.6×" over "16mm". The selected lens shows the viewfinder's zoom
 * (#71): zoomed to 2.6× on the main camera it reads "2.6×" over "62mm", as the zoom ruler does.
 */
data class LensOption(val key: String, val zoom: Float, val equivalentMm: Int) {
    /**
     * Rounded down to a tenth below 1×, as camera apps label lenses (0.66 → "0.6×"); from 1×, to
     * a tenth, without a trailing ".0" (2.6 → "2.6×", 2 → "2×").
     */
    val label: String get() = if (zoom < 1f) {
        "%.1f×".format(Locale.ROOT, floor(zoom * TENTHS) / TENTHS)
    } else {
        val tenths = (zoom * TENTHS).roundToInt()
        if (tenths % TENTHS == 0) "${tenths / TENTHS}×" else "%.1f×".format(Locale.ROOT, tenths / TENTHS.toFloat())
    }

    /** What TalkBack says (Figma layer names): "Ultra-wide, 16 millimetre". */
    val spoken: String get() = (if (zoom < 1f) "Ultra-wide" else "Main") + ", $equivalentMm millimetre"
}
