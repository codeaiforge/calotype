// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.gl

import android.content.Context
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import java.io.IOException

/**
 * Decodes a JPEG for display, downsampled so its longer side is at most [maxSide] px: a 12 MP
 * photo would otherwise take 48 MB of memory to show on a 1080 px screen. Null if unreadable.
 * Lives here because only shared/gl, shared/native and shared/camera touch bitmaps (FSD rule 5).
 */
fun decodeImage(context: Context, uri: Uri, maxSide: Int): ImageBitmap? =
    decode(ImageDecoder.createSource(context.contentResolver, uri), maxSide)

/** [decodeImage] for a file. */
fun decodeImage(file: File, maxSide: Int): ImageBitmap? = if (file.exists()) decode(ImageDecoder.createSource(file), maxSide) else null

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
