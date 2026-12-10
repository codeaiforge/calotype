// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.ml

import kotlin.math.exp

/** Multi-class selfie segmenter classes: 0 background, 1 hair, 2 body skin, 3 face skin, 4 clothes, 5 others. */
internal const val SEGMENTER_CLASSES = 6
private const val BODY_SKIN = 2
private const val FACE_SKIN = 3

/**
 * The segmenter outputs one logit per class and pixel (not probabilities): softmax over the six
 * classes, then body skin + face skin is the probability that the pixel is skin.
 */
internal fun skinProbability(logits: FloatArray): FloatArray = FloatArray(logits.size / SEGMENTER_CLASSES) { px ->
    val base = px * SEGMENTER_CLASSES
    val max = (0 until SEGMENTER_CLASSES).maxOf { logits[base + it] }
    val e = FloatArray(SEGMENTER_CLASSES) { exp(logits[base + it] - max) }
    (e[BODY_SKIN] + e[FACE_SKIN]) / e.sum()
}
