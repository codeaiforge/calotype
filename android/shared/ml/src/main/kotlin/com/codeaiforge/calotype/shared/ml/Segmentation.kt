// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.ml

import kotlin.math.exp

/** Multi-class selfie segmenter classes: 0 background, 1 hair, 2 body skin, 3 face skin, 4 clothes, 5 others. */
internal const val SEGMENTER_CLASSES = 6
private const val BODY_SKIN = 2
private const val FACE_SKIN = 3

private const val BACKGROUND = 0

/** The softmax over the six classes of pixel [px]. */
private fun softmax(logits: FloatArray, px: Int): FloatArray {
    val base = px * SEGMENTER_CLASSES
    val max = (0 until SEGMENTER_CLASSES).maxOf { logits[base + it] }
    val e = FloatArray(SEGMENTER_CLASSES) { exp(logits[base + it] - max) }
    val sum = e.sum()
    return FloatArray(SEGMENTER_CLASSES) { e[it] / sum }
}

/**
 * The segmenter outputs one logit per class and pixel (not probabilities): softmax over the six
 * classes, then body skin + face skin is the probability that the pixel is skin.
 */
internal fun skinProbability(logits: FloatArray): FloatArray = masksFromLogits(logits).first

/** The probability that the pixel is a person: one minus the background class. */
internal fun personProbability(logits: FloatArray): FloatArray = masksFromLogits(logits).second

/** Skin and person probability per pixel from one run's [logits], one softmax per pixel. */
internal fun masksFromLogits(logits: FloatArray): Pair<FloatArray, FloatArray> {
    val pixels = logits.size / SEGMENTER_CLASSES
    val skin = FloatArray(pixels)
    val person = FloatArray(pixels)
    for (px in 0 until pixels) {
        val p = softmax(logits, px)
        skin[px] = p[BODY_SKIN] + p[FACE_SKIN]
        person[px] = 1f - p[BACKGROUND]
    }
    return skin to person
}
