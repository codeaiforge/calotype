// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.ml

import kotlin.math.abs
import kotlin.math.hypot

// How alike two accelerators' outputs of one model are (ADR-0027, docs/tests/model-accelerators.md).

private const val MASK_THRESHOLD = 0.5f
private const val XYZ = 3

/** IoU of the two masks above 0.5; 1 when both are empty. */
internal fun maskIou(a: FloatArray, b: FloatArray): Float {
    require(a.size == b.size) { "masks of ${a.size} and ${b.size} values" }
    var inter = 0
    var union = 0
    for (i in a.indices) {
        val ina = a[i] > MASK_THRESHOLD
        val inb = b[i] > MASK_THRESHOLD
        if (ina && inb) inter++
        if (ina || inb) union++
    }
    return if (union == 0) 1f else inter.toFloat() / union
}

/** Mean 2-D distance between corresponding (x, y, z) landmarks, in the landmarks' units. */
internal fun meanPointError(a: FloatArray, b: FloatArray): Float {
    require(a.size == b.size && a.size % XYZ == 0) { "landmarks of ${a.size} and ${b.size} values" }
    val n = a.size / XYZ
    var sum = 0.0
    for (p in 0 until n) sum += hypot(a[p * XYZ] - b[p * XYZ], a[p * XYZ + 1] - b[p * XYZ + 1])
    return if (n == 0) 0f else (sum / n).toFloat()
}

/** Largest absolute difference between corresponding values. */
internal fun maxAbsDiff(a: FloatArray, b: FloatArray): Float {
    require(a.size == b.size) { "${a.size} and ${b.size} values" }
    return a.indices.maxOfOrNull { abs(a[it] - b[it]) } ?: 0f
}

/** For each reference face, the best box IoU among [other]'s faces, averaged; 1 when neither has faces. */
internal fun faceIou(reference: List<Face>, other: List<Face>): Float = when {
    reference.isEmpty() && other.isEmpty() -> 1f
    reference.isEmpty() || other.isEmpty() -> 0f
    else -> reference.map { r -> other.maxOf { iou(r, it) } }.average().toFloat()
}
