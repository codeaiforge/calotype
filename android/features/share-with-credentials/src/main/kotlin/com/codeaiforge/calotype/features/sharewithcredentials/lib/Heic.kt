// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.sharewithcredentials.lib

import android.graphics.ImageDecoder
import android.util.Log
import androidx.heifwriter.HeifWriter
import java.io.File
import java.nio.ByteBuffer

private const val TAG = "CalotypeShare"

/** HEIC quality: visually the same as the JPEG, about half its size. */
private const val QUALITY = 90

/** How long the encoder may take to finish one photo. */
private const val STOP_TIMEOUT_MS = 10_000L

/**
 * Writes [jpeg] to [out] as HEIC with the phone's HEVC encoder, upright (the decoder applies the
 * JPEG's orientation). False if the phone cannot encode it. A HEIC copy carries no Content
 * Credentials and no EXIF: the core signs JPEGs only. Nor the JPEG's Ultra HDR gain map
 * (ADR-0034): HeifWriter encodes the SDR photo the decoder returns, so the copy is SDR.
 */
internal fun heicCopy(jpeg: ByteArray, out: File): Boolean = try {
    val bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(jpeg))) { decoder, _, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    HeifWriter.Builder(out.path, bitmap.width, bitmap.height, HeifWriter.INPUT_MODE_BITMAP)
        .setQuality(QUALITY)
        .build()
        .use { writer ->
            writer.start()
            writer.addBitmap(bitmap)
            writer.stop(STOP_TIMEOUT_MS)
        }
    bitmap.recycle()
    true
} catch (
    // Decoder, codec or timeout: any failure means no HEIC copy; the user can share a JPEG.
    @Suppress("TooGenericExceptionCaught") e: Exception
) {
    Log.w(TAG, "no HEIC copy", e)
    out.delete()
    false
}
