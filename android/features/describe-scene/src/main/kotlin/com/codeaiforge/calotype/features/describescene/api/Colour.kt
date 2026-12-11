// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.describescene.api

import kotlin.math.max
import kotlin.math.min

// Lightness (the largest channel, 0..1) and saturation bands for neutral names.
private const val DARK = 0.2f
private const val DIM = 0.4f
private const val LIGHT = 0.55f
private const val WHITE = 0.8f
private const val WHITE_SATURATION = 0.12f
private const val NEUTRAL_SATURATION = 0.18f

/** Brown is a dim orange. */
private const val BROWN_BELOW = 0.6f

private const val SECTOR = 60f
private const val SECTORS = 6f
private const val GREEN_SECTOR = 2f
private const val BLUE_SECTOR = 4f
private const val FULL_TURN = 360f

/** Hue bands, degrees: a band runs from the previous limit up to its own. */
private val HUES =
    listOf(
        20f to "red",
        45f to "orange",
        70f to "yellow",
        160f to "green",
        200f to "turquoise",
        260f to "blue",
        330f to "purple",
        FULL_TURN to "red"
    )

private fun hue(r: Float, g: Float, b: Float, hi: Float, lo: Float): Float {
    val d = hi - lo
    val h = when (hi) {
        r -> SECTOR * (((g - b) / d) % SECTORS)
        g -> SECTOR * ((b - r) / d + GREEN_SECTOR)
        else -> SECTOR * ((r - g) / d + BLUE_SECTOR)
    }
    return if (h < 0f) h + FULL_TURN else h
}

/** The background's colour in plain words ("white", "light grey", "dark blue"), from its mean. */
internal fun colourName(rgb: Triple<Float, Float, Float>): String {
    val (r, g, b) = rgb
    val hi = max(r, max(g, b))
    val lo = min(r, min(g, b))
    val saturation = if (hi > 0f) (hi - lo) / hi else 0f
    val neutral =
        when {
            hi < DARK -> "dark"
            saturation >= NEUTRAL_SATURATION -> null
            hi > WHITE && saturation < WHITE_SATURATION -> "white"
            hi > LIGHT -> "light grey"
            else -> "grey"
        }
    if (neutral != null) return neutral
    val name = HUES.first { hue(r, g, b, hi, lo) < it.first }.second.let { if (it == "orange" && hi < BROWN_BELOW) "brown" else it }
    return if (hi < DIM) "dark $name" else name
}
