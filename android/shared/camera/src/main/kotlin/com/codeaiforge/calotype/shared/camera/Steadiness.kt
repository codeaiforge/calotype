// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.camera

/** Blur per frame (RAW px) the burst exposure rule accepts: calotype-pipeline's `BLUR_BUDGET_PX` (#97). */
internal const val STEADY_BLUR_BUDGET_PX = 6f

/** Share of the gyroscope's motion left in the frame with OIS on: calotype-pipeline's `OIS_RESIDUAL`. */
internal const val STEADY_OIS_RESIDUAL = 0.4f

/** The ring is empty at this many budgets of predicted blur (full at one, linear between). */
internal const val STEADY_EMPTY_AT_BUDGETS = 3f

private const val NS_TO_S = 1e-9f

/** The motion is averaged over this long: the arc follows the hand, not each tremor. */
internal const val STEADY_WINDOW_NS = 300_000_000L

/**
 * The shutter ring's steadiness, 0..1 (#102): the blur one burst frame of [exposureNs] would have at
 * the hand's [rateDegPerS] (the rule of calotype-pipeline's `blur_px`: rate × focal length × OIS
 * residual × exposure), against the 6 px budget. 1 up to the budget, 0 at three times it. Null
 * rate (no gyroscope) gives null.
 */
fun steadinessFill(rateDegPerS: Float?, exposureNs: Long, focalPx: Float, oisOn: Boolean): Float? {
    if (rateDegPerS == null) return null
    val residual = if (oisOn) STEADY_OIS_RESIDUAL else 1f
    val blur = Math.toRadians(rateDegPerS.toDouble()).toFloat() * focalPx * residual * exposureNs * NS_TO_S
    val over = (blur / STEADY_BLUR_BUDGET_PX - 1f) / (STEADY_EMPTY_AT_BUDGETS - 1f)
    return (1f - over).coerceIn(0f, 1f)
}
