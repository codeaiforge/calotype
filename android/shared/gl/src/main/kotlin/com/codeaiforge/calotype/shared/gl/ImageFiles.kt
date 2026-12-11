// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.gl

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntSize
import java.io.File
import java.io.IOException

/**
 * Decodes a JPEG for display, downsampled so its longer side is at most [maxSide] px: a 12 MP
 * photo would otherwise take 48 MB of memory to show on a 1080 px screen. Null if unreadable.
 * Lives here because only shared/gl, shared/native and shared/camera touch bitmaps (FSD rule 5).
 */
fun decodeImage(context: Context, uri: Uri, maxSide: Int): ImageBitmap? =
    decode(ImageDecoder.createSource(context.contentResolver, uri), maxSide)

/** The image's full size in px, read from its header only; null if unreadable. */
fun imageSize(context: Context, uri: Uri): IntSize? = try {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    IntSize(options.outWidth, options.outHeight).takeIf { it.width > 0 && it.height > 0 }
} catch (_: IOException) {
    null
}

/** [decodeImage] for a file. */
fun decodeImage(file: File, maxSide: Int): ImageBitmap? = if (file.exists()) decode(ImageDecoder.createSource(file), maxSide) else null

/** An image from the core's packed RGB (3 bytes a pixel, rows top to bottom), for display. */
fun rgbImage(width: Int, height: Int, rgb: ByteArray): ImageBitmap {
    val pixels =
        IntArray(width * height) { i ->
            val o = i * RGB_BYTES
            OPAQUE or ((rgb[o].toInt() and BYTE) shl RED_SHIFT) or ((rgb[o + 1].toInt() and BYTE) shl GREEN_SHIFT) or
                (rgb[o + 2].toInt() and BYTE)
        }
    return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888).asImageBitmap()
}

private const val RGB_BYTES = 3
private const val BYTE = 0xFF
private const val OPAQUE = -0x1000000
private const val RED_SHIFT = 16
private const val GREEN_SHIFT = 8

private fun decode(source: ImageDecoder.Source, maxSide: Int): ImageBitmap? = try {
    ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        val longer = maxOf(info.size.width, info.size.height)
        if (longer > maxSide) {
            val scale = maxSide.toFloat() / longer
            decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
        }
    }.asImageBitmap()
} catch (_: IOException) {
    null
}
