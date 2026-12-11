// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.lib

import android.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToLong

/** Seconds of arc are written in 1/10000 s (about 3 mm); altitude in millimetres. */
private const val SECONDS_DENOMINATOR = 10_000L
private const val ALTITUDE_DENOMINATOR = 1_000L
private const val MINUTES_PER_DEGREE = 60
private const val SECONDS_PER_MINUTE = 60

/** Every GPS tag the platform ExifInterface knows: removing them all drops the GPS directory itself. */
private val GPS_TAGS =
    listOf(
        ExifInterface.TAG_GPS_VERSION_ID, ExifInterface.TAG_GPS_LATITUDE_REF, ExifInterface.TAG_GPS_LATITUDE,
        ExifInterface.TAG_GPS_LONGITUDE_REF, ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_SATELLITES,
        ExifInterface.TAG_GPS_STATUS, ExifInterface.TAG_GPS_MEASURE_MODE, ExifInterface.TAG_GPS_DOP,
        ExifInterface.TAG_GPS_SPEED_REF, ExifInterface.TAG_GPS_SPEED, ExifInterface.TAG_GPS_TRACK_REF,
        ExifInterface.TAG_GPS_TRACK, ExifInterface.TAG_GPS_IMG_DIRECTION_REF, ExifInterface.TAG_GPS_IMG_DIRECTION,
        ExifInterface.TAG_GPS_MAP_DATUM, ExifInterface.TAG_GPS_DEST_LATITUDE_REF, ExifInterface.TAG_GPS_DEST_LATITUDE,
        ExifInterface.TAG_GPS_DEST_LONGITUDE_REF, ExifInterface.TAG_GPS_DEST_LONGITUDE, ExifInterface.TAG_GPS_DEST_BEARING_REF,
        ExifInterface.TAG_GPS_DEST_BEARING, ExifInterface.TAG_GPS_DEST_DISTANCE_REF, ExifInterface.TAG_GPS_DEST_DISTANCE,
        ExifInterface.TAG_GPS_PROCESSING_METHOD, ExifInterface.TAG_GPS_AREA_INFORMATION, ExifInterface.TAG_GPS_DATESTAMP,
        ExifInterface.TAG_GPS_DIFFERENTIAL
    )

/**
 * [jpeg] with [fix] in its EXIF GPS tags, the rest of the file as it was (no re-encoding). Null if
 * the EXIF could not be written; the caller then keeps the photo without a place.
 */
fun withGps(jpeg: ByteArray, fix: GeoFix, tempDir: File): ByteArray? = editExif(jpeg, tempDir) { exif ->
    exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, if (fix.latitude < 0) "S" else "N")
    exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE, dms(fix.latitude))
    exif.setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, if (fix.longitude < 0) "W" else "E")
    exif.setAttribute(ExifInterface.TAG_GPS_LONGITUDE, dms(fix.longitude))
    fix.altitude?.let {
        exif.setAttribute(ExifInterface.TAG_GPS_ALTITUDE_REF, if (it < 0) "1" else "0")
        exif.setAttribute(ExifInterface.TAG_GPS_ALTITUDE, "${(abs(it) * ALTITUDE_DENOMINATOR).roundToLong()}/$ALTITUDE_DENOMINATOR")
    }
    exif.setAttribute(ExifInterface.TAG_GPS_DATESTAMP, utc("yyyy:MM:dd").format(Date(fix.timeMs)))
    exif.setAttribute(ExifInterface.TAG_GPS_TIMESTAMP, utc("HH:mm:ss").format(Date(fix.timeMs)))
}

/**
 * [jpeg] with the GPS tags of [source] copied as they are, or null when [source] has no readable
 * place (none, or hidden by Android) or the EXIF could not be written.
 */
fun withGpsOf(source: ByteArray, jpeg: ByteArray, tempDir: File): ByteArray? {
    val from = read(source)?.takeIf { hasReadableGps(it) } ?: return null
    val tags = GPS_TAGS.mapNotNull { tag -> from.getAttribute(tag)?.let { tag to it } }
    return editExif(jpeg, tempDir) { exif -> tags.forEach { (tag, value) -> exif.setAttribute(tag, value) } }
}

/** [jpeg] without any EXIF GPS tag; null if the EXIF could not be rewritten (then do not share it). */
fun withoutGps(jpeg: ByteArray, tempDir: File): ByteArray? = if (!hasGpsTags(jpeg)) {
    jpeg
} else {
    editExif(jpeg, tempDir) { exif -> GPS_TAGS.forEach { exif.setAttribute(it, null) } }
}

/** True when [jpeg] has any EXIF GPS tag, readable or not (a redacted read keeps the tags, zeroed). */
fun hasGpsTags(jpeg: ByteArray): Boolean = read(jpeg)?.let { exif -> GPS_TAGS.any { exif.getAttribute(it) != null } } ?: false

/** True when [jpeg] has a place that can be read (not hidden by Android). */
fun hasReadableGps(jpeg: ByteArray): Boolean = read(jpeg)?.let(::hasReadableGps) ?: false

private fun hasReadableGps(exif: ExifInterface): Boolean = exif.getLatLong(FloatArray(2))

/** "40/1,38/1,123456/10000": degrees, minutes, seconds of |[degrees]|. */
private fun dms(degrees: Double): String {
    val totalSeconds = (abs(degrees) * MINUTES_PER_DEGREE * SECONDS_PER_MINUTE * SECONDS_DENOMINATOR).roundToLong()
    val perMinute = SECONDS_PER_MINUTE * SECONDS_DENOMINATOR
    val perDegree = MINUTES_PER_DEGREE * perMinute
    val d = totalSeconds / perDegree
    val m = totalSeconds % perDegree / perMinute
    val s = totalSeconds % perMinute
    return "$d/1,$m/1,$s/$SECONDS_DENOMINATOR"
}

private fun utc(pattern: String) = SimpleDateFormat(pattern, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }

private fun read(jpeg: ByteArray): ExifInterface? = try {
    ExifInterface(ByteArrayInputStream(jpeg))
} catch (_: IOException) {
    null
}

/** Writes [jpeg] to a temporary file, edits its EXIF in place, and reads it back. */
private fun editExif(jpeg: ByteArray, tempDir: File, edit: (ExifInterface) -> Unit): ByteArray? {
    tempDir.mkdirs()
    val file = File.createTempFile("exif", ".jpg", tempDir)
    return try {
        file.writeBytes(jpeg)
        val exif = ExifInterface(file.path)
        edit(exif)
        exif.saveAttributes()
        file.readBytes()
    } catch (_: IOException) {
        null
    } finally {
        file.delete()
    }
}
