// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.widgets.lensswitcher.api

import java.util.Locale
import kotlin.math.floor

private const val TENTHS = 10f

/** One lens in the switcher: "0.6×" over "16mm". */
data class LensOption(val key: String, val zoom: Float, val equivalentMm: Int) {
    /** Rounded down to a tenth below 1×, as camera apps label lenses: 0.66 → "0.6×". */
    val label: String get() = if (zoom >=
        1f
    ) {
        "%.0f×".format(Locale.ROOT, zoom)
    } else {
        "%.1f×".format(Locale.ROOT, floor(zoom * TENTHS) / TENTHS)
    }

    /** What TalkBack says (Figma layer names): "Ultra-wide, 16 millimetre". */
    val spoken: String get() = (if (zoom < 1f) "Ultra-wide" else "Main") + ", $equivalentMm millimetre"
}
