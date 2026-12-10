// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.storage

import android.content.Context
import android.net.Uri
import java.io.IOException

/** The bytes of a gallery entry, or null if it cannot be read. */
fun readFromGallery(context: Context, uri: Uri): ByteArray? = try {
    context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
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
