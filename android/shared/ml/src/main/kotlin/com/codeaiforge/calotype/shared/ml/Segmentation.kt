// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.ml

import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Multi-class selfie segmenter classes: 0 background, 1 hair, 2 body skin, 3 face skin, 4 clothes, 5 others. */
internal const val SEGMENTER_CLASSES = 6
private const val BODY_SKIN = 2
private const val FACE_SKIN = 3
private const val OTHERS = 5

/** How far around the face, as a share of its size, the "others" class still counts as the person. */
private const val ACCESSORY_REACH = 0.1f
private const val MIN_REACH_PX = 2
private const val FACE_IF_ABOVE = 0.5f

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

/**
 * The probability that the pixel is a person: one minus the background class, where "others"
 * (glasses, earrings, hats) counts only close around the face. Further out it is mostly
 * something behind the head that the segmenter took for a hat, such as a treetop (ADR-0046).
 */
internal fun personProbability(logits: FloatArray): FloatArray = masksFromLogits(logits).second

/** Skin and person probability per pixel from one run's [logits], one softmax per pixel. */
internal fun masksFromLogits(logits: FloatArray): Pair<FloatArray, FloatArray> {
    val pixels = logits.size / SEGMENTER_CLASSES
    val skin = FloatArray(pixels)
    val person = FloatArray(pixels)
    val others = FloatArray(pixels)
    val face = FloatArray(pixels)
    for (px in 0 until pixels) {
        val p = softmax(logits, px)
        skin[px] = p[BODY_SKIN] + p[FACE_SKIN]
        person[px] = 1f - p[BACKGROUND] - p[OTHERS]
        others[px] = p[OTHERS]
        if (p[FACE_SKIN] > FACE_IF_ABOVE) face[px] = 1f
    }
    val near = nearFace(face)
    for (px in 0 until pixels) person[px] += near[px] * others[px]
    return skin to person
}

/**
 * 1 within r of the face, falling softly to 0 at 3r: the face grown by 2r, then box-averaged
 * over r, with r = [ACCESSORY_REACH] × √(face area). The mask is square (the segmenter's input).
 */
private fun nearFace(face: FloatArray): FloatArray {
    val area = face.sum()
    if (area == 0f) return FloatArray(face.size)
    val w = sqrt(face.size.toFloat()).roundToInt()
    val h = face.size / w
    val r = maxOf(MIN_REACH_PX, (ACCESSORY_REACH * sqrt(area)).roundToInt())
    val grown = rowsThenColumns(face, w, h) { slide(it, 2 * r, max = true) }
    return rowsThenColumns(grown, w, h) { slide(it, r, max = false) }
}

/** [op] over every row of the [w]×[h] image [src], then over every column of the result. */
private fun rowsThenColumns(src: FloatArray, w: Int, h: Int, op: (FloatArray) -> FloatArray): FloatArray {
    val rows = FloatArray(src.size)
    for (y in 0 until h) op(src.copyOfRange(y * w, y * w + w)).copyInto(rows, y * w)
    val out = FloatArray(src.size)
    for (x in 0 until w) op(FloatArray(h) { rows[it * w + x] }).forEachIndexed { y, v -> out[y * w + x] = v }
    return out
}

// ponytail: O(n × r) sliding max and mean, about 2.7 M steps at 256² and r 7; running sums if it shows.
private fun slide(line: FloatArray, r: Int, max: Boolean): FloatArray = FloatArray(line.size) { i ->
    val window = maxOf(0, i - r)..minOf(line.size - 1, i + r)
    if (max) window.maxOf { line[it] } else window.sumOf { line[it].toDouble() }.toFloat() / (window.last - window.first + 1)
}
