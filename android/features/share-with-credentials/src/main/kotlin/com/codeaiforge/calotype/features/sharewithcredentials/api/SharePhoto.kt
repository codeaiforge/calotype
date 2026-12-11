// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.sharewithcredentials.api

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.codeaiforge.calotype.entities.burst.api.KeptBursts
import com.codeaiforge.calotype.entities.photo.api.Photo
import com.codeaiforge.calotype.entities.photo.api.PhotoLibrary
import com.codeaiforge.calotype.entities.processingrecord.api.RecordSummary
import com.codeaiforge.calotype.features.sharewithcredentials.lib.hasCredentials
import com.codeaiforge.calotype.features.sharewithcredentials.lib.heicCopy
import com.codeaiforge.calotype.features.sharewithcredentials.lib.withoutCredentials
import com.codeaiforge.calotype.shared.c2pa.ContentCredentials
import com.codeaiforge.calotype.shared.nativebridge.CalotypeCore
import java.io.File

/** The copies made for one share, ready for the system share sheet. */
class SharedCopies(val uris: List<Uri>, val mimeType: String)

/**
 * Screen 29: makes the copy of a photo that leaves the phone, as [ShareOptions] say, in the app's
 * cache. The gallery photo, its record and its kept raw frames are only read. Blocking (file and
 * image work): call off the main thread.
 */
class SharePhoto(private val context: Context) {
    private val library = PhotoLibrary(context)
    private val dir = File(context.cacheDir, "shared")

    /** How many bytes the DNG adds, or null when no raw frames are kept for [photo]. */
    fun rawBytes(photo: Photo): Long? = runCatching { rawFrame(photo)?.let { CalotypeCore.keptFrameSize(it.path) } }.getOrNull()

    /** The copies for [photo], or null when its JPEG cannot be read or a copy cannot be made. */
    fun prepare(photo: Photo, options: ShareOptions): SharedCopies? {
        // Copies of an earlier share are no longer needed once a new one starts.
        dir.deleteRecursively()
        dir.mkdirs()
        val wanted = if (options.includeRaw) 2 else 1
        val files = listOfNotNull(image(photo, options), if (options.includeRaw) dng(photo) else null)
        if (files.size != wanted) return null
        val mime =
            when {
                files.size > 1 -> "image/*"
                options.heic -> "image/heic"
                else -> "image/jpeg"
            }
        return SharedCopies(files.map { FileProvider.getUriForFile(context, "${context.packageName}.shared", it) }, mime)
    }

    /** The photo as HEIC, or as JPEG with or without its Content Credentials; null if it cannot be made. */
    private fun image(photo: Photo, options: ShareOptions): File? {
        val original = library.current(photo) ?: return null
        if (options.heic) return File(dir, "${photo.name}.heic").takeIf { heicCopy(original.jpeg, it) }
        val bytes = if (options.attachRecord) signed(original.jpeg, original.recordJson) else withoutCredentials(original.jpeg)
        return File(dir, "${photo.name}.jpg").apply { writeBytes(bytes) }
    }

    /** The JPEG with Content Credentials: as saved, or signed now if signing failed at capture. */
    private fun signed(jpeg: ByteArray, recordJson: String): ByteArray =
        if (hasCredentials(jpeg)) jpeg else ContentCredentials(context.filesDir).attach(jpeg, recordJson).first

    /** The burst's reference frame (the one the others were aligned to), kept for re-developing. */
    private fun rawFrame(photo: Photo): File? {
        val burst = KeptBursts.of(context.filesDir).all().find { it.photo == photo.name } ?: return null
        val reference = library.recordJson(photo)?.let(RecordSummary::parse)?.referenceIndex ?: 0
        return burst.frame(reference) ?: burst.frame(0)
    }

    private fun dng(photo: Photo): File? = runCatching {
        val frame = rawFrame(photo) ?: return null
        File(dir, "${photo.name}.dng").also { CalotypeCore.unpackKept(frame.path, it.path) }
    }.getOrNull()
}

/**
 * Opens the system share sheet for [uris] (the gallery's photos or [SharedCopies]). Only the app
 * the user picks may read them, and only for this share. False if nothing can receive them.
 */
fun sendToShareSheet(context: Context, uris: List<Uri>, mimeType: String = "image/jpeg", title: String = "Share photo"): Boolean {
    if (uris.isEmpty()) return false
    val send =
        if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.single())
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }.setType(mimeType).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    return try {
        context.startActivity(Intent.createChooser(send, title))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}
