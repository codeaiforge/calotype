// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.storage

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore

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

/** A file of this app's gallery folder that is in the system trash, and when the system deletes it. */
class TrashedFile(val displayName: String, val uri: Uri, val expiresAtMs: Long)

private const val MS_PER_S = 1000L

/** This app's gallery files in the system trash (deleted for good when they expire, ~30 days). */
fun trashedInGallery(context: Context): List<TrashedFile> {
    val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    val projection = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME, MediaStore.MediaColumns.DATE_EXPIRES)
    val args =
        Bundle().apply {
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY)
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.Images.Media.RELATIVE_PATH} = ?")
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf("$GALLERY_FOLDER/"))
        }
    val out = mutableListOf<TrashedFile>()
    context.contentResolver.query(collection, projection, args, null)?.use { c ->
        while (c.moveToNext()) {
            out += TrashedFile(c.getString(1), ContentUris.withAppendedId(collection, c.getLong(0)), c.getLong(2) * MS_PER_S)
        }
    }
    return out
}

/** Deletes a trashed gallery file for good. False if the system refuses (not this app's file). */
fun deleteTrashedFromGallery(context: Context, uri: Uri): Boolean = try {
    // Operations skip trashed items unless asked to include them.
    val args = Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE) }
    context.contentResolver.delete(uri, args) > 0
} catch (_: SecurityException) {
    false
}
