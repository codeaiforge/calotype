// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.ml

import kotlin.math.max
import kotlin.math.min

/** An RGB image, 8 bits per channel, row-major (what the core's preview returns). */
class RgbImage(val width: Int, val height: Int, val rgb: ByteArray) {
    init {
        require(rgb.size == width * height * CHANNELS) { "${rgb.size} bytes for a ${width}x$height RGB image" }
    }
}

/** Where the image sits inside a square model input: its size and offset, in input pixels. */
data class Placement(val scale: Float, val offsetX: Float, val offsetY: Float)

internal const val CHANNELS = 3
private const val HALF = 127.5f
private const val BYTE_MASK = 0xFF

/** Pixel centres sit half a pixel in from the pixel's corner. */
private const val CENTRE = 0.5f

/**
 * Bilinear resize to a `size`×`size` float tensor in [-1, 1] (MediaPipe's normalisation).
 * [letterbox] keeps the aspect ratio and pads with black, as the face detector expects;
 * otherwise the image is stretched to the square, as the segmenter expects.
 */
fun toTensor(image: RgbImage, size: Int, letterbox: Boolean): Pair<FloatArray, Placement> {
    val sx = size.toFloat() / image.width
    val sy = size.toFloat() / image.height
    val (scaleX, scaleY) = if (letterbox) min(sx, sy).let { it to it } else sx to sy
    val offX = (size - image.width * scaleX) * CENTRE
    val offY = (size - image.height * scaleY) * CENTRE
    val out = FloatArray(size * size * CHANNELS) { -1f }
    for (y in 0 until size) {
        val fy = (y + CENTRE - offY) / scaleY - CENTRE
        if (fy < -CENTRE || fy > image.height - CENTRE) continue
        for (x in 0 until size) {
            val fx = (x + CENTRE - offX) / scaleX - CENTRE
            if (fx < -CENTRE || fx > image.width - CENTRE) continue
            for (c in 0 until CHANNELS) out[(y * size + x) * CHANNELS + c] = sample(image, fx, fy, c) / HALF - 1f
        }
    }
    return out to Placement(if (letterbox) scaleX else 1f, offX, offY)
}

private fun sample(image: RgbImage, fx: Float, fy: Float, c: Int): Float {
    val x0 = fx.toInt().coerceIn(0, image.width - 1)
    val y0 = fy.toInt().coerceIn(0, image.height - 1)
    val x1 = min(x0 + 1, image.width - 1)
    val y1 = min(y0 + 1, image.height - 1)
    val ax = (fx - x0).coerceIn(0f, 1f)
    val ay = (fy - y0).coerceIn(0f, 1f)
    fun at(x: Int, y: Int) = (image.rgb[(y * image.width + x) * CHANNELS + c].toInt() and BYTE_MASK).toFloat()
    val top = at(x0, y0) * (1 - ax) + at(x1, y0) * ax
    val bottom = at(x0, y1) * (1 - ax) + at(x1, y1) * ax
    return max(0f, top * (1 - ay) + bottom * ay)
}
