// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.camera

import java.nio.ByteBuffer

/**
 * An image as planar YUV 4:2:0, full range (JFIF): [y] is [width] × [height], [u] (Cb) and [v]
 * (Cr) are ⌈width/2⌉ × ⌈height/2⌉, each row-major without padding.
 */
class Yuv420(val width: Int, val height: Int, val y: ByteArray, val u: ByteArray, val v: ByteArray) {
    val chromaWidth: Int get() = (width + 1) / 2
    val chromaHeight: Int get() = (height + 1) / 2

    init {
        require(y.size == width * height) { "Y: ${y.size} bytes for $width × $height" }
        require(u.size == chromaWidth * chromaHeight && v.size == u.size) { "chroma: ${u.size} + ${v.size} bytes" }
    }
}

/** One plane of an image to write into, as `android.media.Image.Plane` describes it. */
internal class PlaneTarget(val buffer: ByteBuffer, val rowStride: Int, val pixelStride: Int)

/**
 * Writes [yuv] into the Y, U and V planes of a YUV_420_888 image, whatever their layout: planar,
 * or chroma interleaved either way (NV12, NV21: U and V buffers one byte apart). Interleaved rows
 * go in whole; other layouts byte by byte.
 */
internal fun writeYuv420(yuv: Yuv420, y: PlaneTarget, u: PlaneTarget, v: PlaneTarget) {
    writeRows(y, yuv.y, yuv.width, yuv.height)
    val (w, h) = yuv.chromaWidth to yuv.chromaHeight
    when {
        u.pixelStride == 1 && v.pixelStride == 1 -> {
            writeRows(u, yuv.u, w, h)
            writeRows(v, yuv.v, w, h)
        }
        u.pixelStride == 2 && v.pixelStride == 2 && u.rowStride == v.rowStride && startsJustBefore(u.buffer, v.buffer) ->
            writeInterleaved(u, v, yuv.u, yuv.v, w, h)
        u.pixelStride == 2 && v.pixelStride == 2 && u.rowStride == v.rowStride && startsJustBefore(v.buffer, u.buffer) ->
            writeInterleaved(v, u, yuv.v, yuv.u, w, h)
        else -> {
            writeBytes(u, yuv.u, w, h)
            writeBytes(v, yuv.v, w, h)
        }
    }
}

private fun writeRows(plane: PlaneTarget, src: ByteArray, width: Int, height: Int) {
    if (plane.pixelStride != 1) return writeBytes(plane, src, width, height)
    val buffer = plane.buffer.duplicate()
    if (plane.rowStride == width) {
        buffer.position(0)
        buffer.put(src, 0, width * height)
        return
    }
    for (row in 0 until height) {
        buffer.position(row * plane.rowStride)
        buffer.put(src, row * width, width)
    }
}

private fun writeBytes(plane: PlaneTarget, src: ByteArray, width: Int, height: Int) {
    val buffer = plane.buffer
    for (row in 0 until height) {
        for (col in 0 until width) buffer.put(row * plane.rowStride + col * plane.pixelStride, src[row * width + col])
    }
}

private const val MARK_A: Byte = 0x5A
private const val MARK_B: Byte = -0x5B

/**
 * True when [second]'s memory starts one byte after [first]'s (interleaved chroma): a byte
 * written at [first] index 1 shows at [second] index 0. Both test bytes are put back.
 */
internal fun startsJustBefore(first: ByteBuffer, second: ByteBuffer): Boolean {
    if (first.limit() < 2 || second.limit() < 1) return false
    val kept = first.get(1)
    val shared =
        listOf(MARK_A, MARK_B).all { mark ->
            first.put(1, mark)
            second.get(0) == mark
        }
    first.put(1, kept)
    return shared
}

/**
 * Interleaved chroma, [first] the plane that starts one byte earlier: each row as a b a b … in
 * [first]'s buffer. Its last row ends one byte short (the buffer stops at its last own sample),
 * so that row's final byte goes in through [second].
 */
@Suppress("LongParameterList")
private fun writeInterleaved(first: PlaneTarget, second: PlaneTarget, a: ByteArray, b: ByteArray, width: Int, height: Int) {
    val row = ByteArray(2 * width)
    val buffer = first.buffer.duplicate()
    for (r in 0 until height) {
        for (c in 0 until width) {
            row[2 * c] = a[r * width + c]
            row[2 * c + 1] = b[r * width + c]
        }
        val at = r * first.rowStride
        val n = minOf(row.size, buffer.limit() - at)
        buffer.position(at)
        buffer.put(row, 0, n)
        if (n < row.size) second.buffer.put(r * second.rowStride + 2 * (width - 1), b[r * width + width - 1])
    }
}
