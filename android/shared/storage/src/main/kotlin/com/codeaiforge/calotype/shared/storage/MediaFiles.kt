// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.storage

import android.content.ContentUris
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

/** Writes bytes to a file in app-private storage. */
fun saveAppBytes(context: Context, folder: String, name: String, bytes: ByteArray): File {
    val dir = File(context.filesDir, folder).apply { mkdirs() }
    return File(dir, name).apply { writeBytes(bytes) }
}

/** A file in app-private storage (it may not exist). */
fun appFile(context: Context, folder: String, name: String): File = File(File(context.filesDir, folder), name)

/** The files in an app-private folder, newest name first. */
fun appFiles(context: Context, folder: String): List<File> =
    File(context.filesDir, folder).listFiles()?.sortedByDescending { it.name }.orEmpty()

/** The gallery entry this app saved as [displayName], or null if it is gone (e.g. deleted elsewhere). */
fun galleryUri(context: Context, displayName: String): Uri? {
    val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    val projection = arrayOf(MediaStore.Images.Media._ID)
    val selection = "${MediaStore.Images.Media.DISPLAY_NAME} = ? AND ${MediaStore.Images.Media.RELATIVE_PATH} = ?"
    context.contentResolver.query(collection, projection, selection, arrayOf(displayName, "$GALLERY_FOLDER/"), null)?.use { c ->
        if (c.moveToFirst()) return ContentUris.withAppendedId(collection, c.getLong(0))
    }
    return null
}

/**
 * Deletes a gallery entry this app created. False if the system refuses, e.g. after a reinstall,
 * when the app no longer owns the file and the user has to delete it in the gallery app.
 */
fun deleteFromGallery(context: Context, uri: Uri): Boolean = try {
    context.contentResolver.delete(uri, null, null) > 0
} catch (_: SecurityException) {
    false
}

/** Deletes everything in app-private storage and the cache. Gallery entries are not touched. */
fun deleteAppFiles(context: Context) {
    context.filesDir.listFiles()?.forEach { it.deleteRecursively() }
    context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
}

/**
 * Moves a gallery entry this app created to the system trash, or back ([trashed] = false). The
 * system deletes trashed items for good after about 30 days. False if the system refuses.
 */
fun setTrashedInGallery(context: Context, uri: Uri, trashed: Boolean): Boolean = try {
    val values = ContentValues().apply { put(MediaStore.MediaColumns.IS_TRASHED, if (trashed) 1 else 0) }
    context.contentResolver.update(uri, values, null, null) > 0
} catch (_: SecurityException) {
    false
}
