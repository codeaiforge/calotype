// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.storage

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import java.io.File
import java.io.IOException

/** Where Calotype's images appear in the phone's gallery. */
const val GALLERY_FOLDER = "Pictures/Calotype"

/**
 * Saves a JPEG to the shared gallery (MediaStore, no storage permission needed). The entry stays
 * pending, so other apps cannot see a half-written file.
 */
fun saveJpegToGallery(context: Context, displayName: String, jpeg: ByteArray): Uri {
    val resolver = context.contentResolver
    val values =
        ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, GALLERY_FOLDER)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
    val uri =
        resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: throw IOException("MediaStore refused a new image")
    var written = false
    try {
        val out = checkNotNull(resolver.openOutputStream(uri)) { "cannot open $uri" }
        out.use { it.write(jpeg) }
        resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        written = true
    } finally {
        // Whatever failed, never leave a pending, half-written entry behind.
        if (!written) resolver.delete(uri, null, null)
    }
    return uri
}

/** Writes a text file in app-private storage (never leaves the phone unless shared). */
fun saveAppText(context: Context, folder: String, name: String, text: String): File {
    val dir = File(context.filesDir, folder).apply { mkdirs() }
    return File(dir, name).apply { writeText(text) }
}
