// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.entities.photo.api

import android.content.Context
import android.net.Uri
import android.text.format.DateUtils
import com.codeaiforge.calotype.shared.storage.appFile
import com.codeaiforge.calotype.shared.storage.appFiles
import com.codeaiforge.calotype.shared.storage.deleteFromGallery
import com.codeaiforge.calotype.shared.storage.deleteTrashedFromGallery
import com.codeaiforge.calotype.shared.storage.galleryUri
import com.codeaiforge.calotype.shared.storage.overwriteInGallery
import com.codeaiforge.calotype.shared.storage.readFromGallery
import com.codeaiforge.calotype.shared.storage.saveAppBytes
import com.codeaiforge.calotype.shared.storage.saveAppText
import com.codeaiforge.calotype.shared.storage.saveJpegToGallery
import com.codeaiforge.calotype.shared.storage.setTrashedInGallery
import com.codeaiforge.calotype.shared.storage.trashedInGallery
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A photo Calotype took, named after the moment it was taken ("CALOTYPE_20261210_092815_533"). */
data class Photo(val name: String) {
    /** When it was taken, from the name; null for a name this app did not make. */
    val takenAt: Date? get() = runCatching { nameFormat().parse(name.removePrefix(PREFIX)) }.getOrNull()

    /** "Today, 21:52", "Yesterday, 21:52" or "8 Dec, 21:52"; the name if the time is unknown. */
    val title: String get() {
        val at = takenAt ?: return name
        val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(at)
        val day =
            when {
                DateUtils.isToday(at.time) -> "Today"
                DateUtils.isToday(at.time + DateUtils.DAY_IN_MILLIS) -> "Yesterday"
                else -> SimpleDateFormat("d MMM", Locale.getDefault()).format(at)
            }
        return "$day, $time"
    }

    companion object {
        private const val PREFIX = "CALOTYPE_"

        private fun nameFormat() = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US)

        fun takenNow(): Photo = Photo(PREFIX + nameFormat().format(Date()))
    }
}

/** A developed photo: its JPEG and ProcessingRecord. */
class PhotoVersion(val jpeg: ByteArray, val recordJson: String)

/** A photo in the system trash, and when the system deletes it for good (epoch ms). */
class TrashedPhoto(val photo: Photo, val uri: Uri, val expiresAtMs: Long)

/**
 * Where a photo's parts live: the JPEG in the phone's gallery (Pictures/Calotype), and in
 * app-private storage its ProcessingRecord and the single-frame "before" image for the review
 * screen. The records list the photos; nothing leaves the phone.
 */
// The one owner of a photo's parts (gallery JPEG, record, before image): add, read, replace, trash.
@Suppress("TooManyFunctions")
class PhotoLibrary(private val context: Context) {
    /** Saves a new photo's JPEG and record; returns its gallery entry. */
    fun add(photo: Photo, jpeg: ByteArray, recordJson: String): Uri {
        val uri = saveJpegToGallery(context, photo.jpegName, jpeg)
        saveAppText(context, RECORDS, photo.recordName, recordJson)
        return uri
    }

    /** Saves the single-frame "before" image for the review comparison. */
    fun addBefore(photo: Photo, jpeg: ByteArray) {
        saveAppBytes(context, BEFORE, photo.jpegName, jpeg)
    }

    /** Photos with a record, newest first. */
    fun photos(): List<Photo> = appFiles(context, RECORDS).filter { it.name.endsWith(".json") }.map { Photo(it.nameWithoutExtension) }

    /** The gallery JPEG, or null when it was deleted outside the app. */
    fun jpeg(photo: Photo): Uri? = galleryUri(context, photo.jpegName)

    fun recordJson(photo: Photo): String? = appFile(context, RECORDS, photo.recordName).takeIf(File::exists)?.readText()

    fun before(photo: Photo): File = appFile(context, BEFORE, photo.jpegName)

    /**
     * Moves the photo's JPEG to the system trash (recoverable for about 30 days; Figma's
     * confirmation rule: recoverable actions get Undo, not a dialog). Returns its gallery entry
     * for [restore], or null if the gallery refused (the app no longer owns the file).
     *
     * The record and before image stay while the JPEG is in the trash, so a restore is instant;
     * [sweep] removes them once the system has deleted the JPEG.
     */
    fun trash(photo: Photo): Uri? = jpeg(photo)?.takeIf { setTrashedInGallery(context, it, trashed = true) }

    /** Photos of this app in the system trash, newest deletion first (Recently deleted, #64). */
    fun trashed(): List<TrashedPhoto> = trashedInGallery(context)
        .filter { it.displayName.endsWith(JPEG_SUFFIX) }
        .map { TrashedPhoto(Photo(it.displayName.removeSuffix(JPEG_SUFFIX)), it.uri, it.expiresAtMs) }
        .sortedByDescending { it.expiresAtMs }

    /** Deletes a trashed photo for good, with its record and before image. False if refused. */
    fun deleteForGood(t: TrashedPhoto): Boolean {
        if (!deleteTrashedFromGallery(context, t.uri)) return false
        appFile(context, RECORDS, t.photo.recordName).delete()
        before(t.photo).delete()
        return true
    }

    /**
     * Removes the record and before image of photos the system has deleted (expired from the
     * trash, or deleted in another app); returns them so their kept bursts can go too.
     */
    fun sweep(): List<Photo> {
        val inTrash = trashed().map { it.photo }.toSet()
        return photos().filter { jpeg(it) == null && it !in inTrash }.onEach {
            appFile(context, RECORDS, it.recordName).delete()
            before(it).delete()
        }
    }

    /** Undoes [trash]. */
    fun restore(uri: Uri): Boolean = setTrashedInGallery(context, uri, trashed = false)

    /**
     * Deletes the photo everywhere. False if the gallery refused (the app no longer owns the file,
     * e.g. after a reinstall); the record and before image are then kept, so nothing is orphaned.
     */
    fun delete(photo: Photo): Boolean {
        val uri = jpeg(photo)
        if (uri != null && !deleteFromGallery(context, uri)) return false
        appFile(context, RECORDS, photo.recordName).delete()
        before(photo).delete()
        return true
    }

    /** What the gallery shows for [photo] now, to put back after [replace]; null if unreadable. */
    fun current(photo: Photo): PhotoVersion? {
        val jpeg = jpeg(photo)?.let { readFromGallery(context, it) } ?: return null
        return PhotoVersion(jpeg, recordJson(photo) ?: return null)
    }

    /** Replaces the photo's JPEG (same gallery entry) and record. False if the gallery refused. */
    fun replace(photo: Photo, version: PhotoVersion): Boolean {
        val uri = jpeg(photo) ?: return false
        if (!overwriteInGallery(context, uri, version.jpeg)) return false
        saveAppText(context, RECORDS, photo.recordName, version.recordJson)
        return true
    }

    private val Photo.jpegName get() = "$name$JPEG_SUFFIX"
    private val Photo.recordName get() = "$name.json"

    private companion object {
        const val RECORDS = "records"
        const val JPEG_SUFFIX = ".jpg"
        const val BEFORE = "before"
    }
}
