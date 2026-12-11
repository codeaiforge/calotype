// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.describescene.api

import com.codeaiforge.calotype.shared.ml.Expression
import com.codeaiforge.calotype.shared.ml.Face
import com.codeaiforge.calotype.shared.ml.RgbImage
import kotlin.math.abs
import kotlin.math.sqrt

private const val BYTE_MASK = 0xFF
private const val MAX_BYTE = 255f
private const val NEARLY_WHITE = 0.96f
private const val THIRD = 3

// Rec. 709 luma weights (on sRGB values: a perceptual brightness, not linear light).
private const val WR = 0.2126f
private const val WG = 0.7152f
private const val WB = 0.0722f

private fun RgbImage.channel(i: Int, c: Int) = (rgb[i * 3 + c].toInt() and BYTE_MASK) / MAX_BYTE

private fun RgbImage.luma(i: Int) = WR * channel(i, 0) + WG * channel(i, 1) + WB * channel(i, 2)

/** Pixel bounds [x0, x1) × [y0, y1) of a region given in 0..1. */
private data class Box(val x0: Int, val y0: Int, val x1: Int, val y1: Int) {
    fun contains(x: Int, y: Int) = x in x0 until x1 && y in y0 until y1

    companion object {
        fun of(face: Face, w: Int, h: Int) =
            Box((face.x0 * w).toInt(), (face.y0 * h).toInt(), (face.x1 * w).toInt().coerceAtMost(w), (face.y1 * h).toInt().coerceAtMost(h))
    }
}

/**
 * Focus: mean absolute Laplacian of luma over [box], divided by luma's standard deviation there,
 * so a dim or flat face is not read as soft. Higher is sharper; depends on the image's scale, so
 * views are measured at one size (the models' 512 px preview).
 */
private fun sharpness(image: RgbImage, box: Box): Float? {
    val w = image.width
    var lap = 0.0
    var sum = 0.0
    var sq = 0.0
    var n = 0
    for (y in maxOf(box.y0, 1) until minOf(box.y1, image.height - 1)) {
        for (x in maxOf(box.x0, 1) until minOf(box.x1, w - 1)) {
            val i = y * w + x
            val l = image.luma(i)
            lap += abs(4 * l - image.luma(i - 1) - image.luma(i + 1) - image.luma(i - w) - image.luma(i + w))
            sum += l
            sq += l * l
            n++
        }
    }
    if (n == 0) return null
    val mean = sum / n
    val sd = sqrt(maxOf(sq / n - mean * mean, 0.0))
    return (lap / n / (sd + SD_FLOOR)).toFloat()
}

private const val SD_FLOOR = 0.02

/** Running sums over a view's pixels: all of them, those in faces, and the rest. */
private class Totals {
    var luma = 0.0
    var white = 0
    private var faceLuma = 0.0
    private var faceN = 0
    private var restLuma = 0.0
    private val rest = DoubleArray(3)
    private var restN = 0

    fun add(image: RgbImage, i: Int, inFace: Boolean) {
        val l = image.luma(i)
        luma += l
        if (l > NEARLY_WHITE) white++
        if (!inFace) {
            restLuma += l
            for (c in 0 until 3) rest[c] += image.channel(i, c)
            restN++
        } else {
            faceLuma += l
            faceN++
        }
    }

    fun faceToBackground() = if (faceN > 0 && restN > 0 && restLuma > 0) ((faceLuma / faceN) / (restLuma / restN)).toFloat() else null

    fun background() =
        if (restN > 0) Triple((rest[0] / restN).toFloat(), (rest[1] / restN).toFloat(), (rest[2] / restN).toFloat()) else Triple(0f, 0f, 0f)
}

/** The [Scene] of an upright [image] with the [faces] the models found and their [expressions]. */
fun measure(image: RgbImage, faces: List<Face>, expressions: List<Expression?> = emptyList(), front: Boolean = false): Scene {
    val w = image.width
    val h = image.height
    val boxes = faces.map { Box.of(it, w, h) }
    val t = Totals()
    for (y in 0 until h) {
        for (x in 0 until w) t.add(image, y * w + x, inFace = boxes.any { it.contains(x, y) })
    }
    val n = (w * h).toDouble()
    val seen =
        faces.mapIndexed { k, f ->
            SeenFace(
                x = (f.x0 + f.x1) / 2,
                y = (f.y0 + f.y1) / 2,
                height = f.y1 - f.y0,
                smile = expressions.getOrNull(k)?.smile,
                eyesClosed = expressions.getOrNull(k)?.eyesClosed,
                width = f.x1 - f.x0
            )
        }.sortedByDescending { it.height }
    val main = faces.withIndex().maxByOrNull { it.value.y1 - it.value.y0 }?.value
    val focusBox = main?.let { Box.of(it, w, h) } ?: Box(w / THIRD, h / THIRD, 2 * w / THIRD, 2 * h / THIRD)
    return Scene(
        faces = seen,
        brightness = (t.luma / n).toFloat(),
        washedOut = (t.white / n).toFloat(),
        sharpness = sharpness(image, focusBox),
        faceToBackground = t.faceToBackground(),
        background = t.background(),
        front = front
    )
}
