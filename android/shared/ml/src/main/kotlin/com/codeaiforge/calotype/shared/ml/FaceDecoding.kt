// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.ml

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * A face box in 0..=1 coordinates of the whole image, with the detector's score, and the eyes
 * (BlazeFace keypoints 0 and 1: the person's right eye, then left) in the same coordinates.
 */
data class Face(
    val x0: Float,
    val y0: Float,
    val x1: Float,
    val y1: Float,
    val score: Float,
    val rightEye: Pair<Float, Float>? = null,
    val leftEye: Pair<Float, Float>? = null
)

/** BlazeFace short range (models/face-detector): 128×128 input, 896 anchors, 16 values each. */
internal object BlazeFaceShortRange {
    const val INPUT = 128
    const val VALUES = 16
    private val strides = listOf(8, 16, 16, 16)

    /**
     * SSD anchors as MediaPipe's face detector builds them: layers with the same stride share a
     * grid, two anchors per layer and cell, anchor centres at the cell centres, unit size.
     */
    val anchors: List<Pair<Float, Float>> by lazy {
        buildList {
            var layer = 0
            while (layer < strides.size) {
                val stride = strides[layer]
                var perCell = 0
                while (layer < strides.size && strides[layer] == stride) {
                    perCell += 2
                    layer++
                }
                val cells = (INPUT + stride - 1) / stride
                for (y in 0 until cells) {
                    for (x in 0 until cells) repeat(perCell) { add((x + 0.5f) / cells to (y + 0.5f) / cells) }
                }
            }
        }
    }
}

private const val SCORE_CLIP = 100f
private const val MIN_SCORE = 0.5f
private const val MAX_OVERLAP = 0.3f

/** Where the keypoints start among a face's 16 values (after the box). */
private const val KEYPOINTS = 4

/**
 * Decodes BlazeFace's raw outputs into faces in 0..=1 coordinates of the original image, undoing
 * the letterbox [placement]; overlapping boxes are merged by non-maximum suppression.
 */
internal fun decodeFaces(regressors: FloatArray, scores: FloatArray, placement: Placement): List<Face> {
    val n = BlazeFaceShortRange.INPUT.toFloat()
    val anchors = BlazeFaceShortRange.anchors
    val candidates =
        anchors.indices.mapNotNull { i ->
            val score = 1f / (1f + exp(-scores[i].coerceIn(-SCORE_CLIP, SCORE_CLIP)))
            if (score < MIN_SCORE) return@mapNotNull null
            val r = i * BlazeFaceShortRange.VALUES
            val (ax, ay) = anchors[i]
            val cx = regressors[r] / n + ax
            val cy = regressors[r + 1] / n + ay
            val w = regressors[r + 2] / n
            val h = regressors[r + 3] / n

            // Input-tensor 0..1 coordinates back to the image's own 0..1 coordinates.
            fun ux(v: Float) = ((v * n - placement.offsetX) / (n - 2 * placement.offsetX)).coerceIn(0f, 1f)
            fun uy(v: Float) = ((v * n - placement.offsetY) / (n - 2 * placement.offsetY)).coerceIn(0f, 1f)

            // Keypoints follow the box: x, y per point, offset from the anchor like the centre.
            fun keypoint(k: Int) = ux(regressors[r + KEYPOINTS + 2 * k] / n + ax) to uy(regressors[r + KEYPOINTS + 2 * k + 1] / n + ay)
            Face(ux(cx - w / 2), uy(cy - h / 2), ux(cx + w / 2), uy(cy + h / 2), score, keypoint(0), keypoint(1))
        }
    val kept = mutableListOf<Face>()
    for (f in candidates.sortedByDescending { it.score }) if (kept.none { iou(it, f) > MAX_OVERLAP }) kept += f
    return kept
}

internal fun iou(a: Face, b: Face): Float {
    val w = max(0f, min(a.x1, b.x1) - max(a.x0, b.x0))
    val h = max(0f, min(a.y1, b.y1) - max(a.y0, b.y0))
    val inter = w * h
    val union = (a.x1 - a.x0) * (a.y1 - a.y0) + (b.x1 - b.x0) * (b.y1 - b.y0) - inter
    return if (union > 0f) inter / union else 0f
}
