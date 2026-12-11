// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.storage

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import java.io.IOException

/**
 * The bytes of a gallery entry, or null if it cannot be read. Android hides the EXIF place of
 * gallery files (zeroes it) from apps without ACCESS_MEDIA_LOCATION, even from the app that saved
 * them; with that permission the file is read as saved, so its Content Credentials still match.
 */
fun readFromGallery(context: Context, uri: Uri): ByteArray? = try {
    val original =
        context.checkSelfPermission(Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED
    context.contentResolver.openInputStream(if (original) MediaStore.setRequireOriginal(uri) else uri)?.use { it.readBytes() }
} catch (_: IOException) {
    null
} catch (_: SecurityException) {
    null
}

/**
 * Replaces the bytes of a gallery entry this app created, keeping its name and place. False if the
 * system refuses (the app no longer owns it).
 */
fun overwriteInGallery(context: Context, uri: Uri, bytes: ByteArray): Boolean = try {
    context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } != null
} catch (_: IOException) {
    false
} catch (_: SecurityException) {
    false
}
