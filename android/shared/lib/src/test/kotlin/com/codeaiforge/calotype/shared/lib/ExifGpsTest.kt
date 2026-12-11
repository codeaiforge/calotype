// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.lib

import android.graphics.Bitmap
import android.graphics.Color
import android.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** The place goes into the EXIF and out again without touching the image data (ADR-0023). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ExifGpsTest {
    private val temp: File = Files.createTempDirectory("exif-test").toFile()

    // Thessaloniki's White Tower, 5 m up, on 2026-12-11 09:30:00 UTC.
    private val fix = GeoFix(40.626446, 22.948426, 5.0, 1_796_981_400_000L)

    private val plain: ByteArray =
        ByteArrayOutputStream().also { out ->
            Bitmap.createBitmap(32, 24, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(200, 120, 40)) }
                .compress(Bitmap.CompressFormat.JPEG, 90, out)
        }.toByteArray()

    private fun exif(jpeg: ByteArray) = ExifInterface(ByteArrayInputStream(jpeg))

    /** Everything from the start of scan on: the compressed pixels. */
    private fun scan(jpeg: ByteArray): ByteArray {
        val i = (2 until jpeg.size - 1).first { jpeg[it] == 0xFF.toByte() && jpeg[it + 1] == 0xDA.toByte() }
        return jpeg.copyOfRange(i, jpeg.size)
    }

    @Test
    fun writes_a_readable_place_and_keeps_the_pixels() {
        assertFalse(hasGpsTags(plain))
        val placed = checkNotNull(withGps(plain, fix, temp))
        val latLong = FloatArray(2)
        assertTrue(exif(placed).getLatLong(latLong))
        assertEquals(fix.latitude, latLong[0].toDouble(), 1e-5)
        assertEquals(fix.longitude, latLong[1].toDouble(), 1e-5)
        assertEquals(5.0, exif(placed).getAltitude(0.0), 1e-3)
        assertEquals("2026:12:11", exif(placed).getAttribute(ExifInterface.TAG_GPS_DATESTAMP))
        assertTrue(hasGpsTags(placed) && hasReadableGps(placed))
        assertArrayEquals(scan(plain), scan(placed))
        assertTrue("temporary files are removed", temp.listFiles().isNullOrEmpty())
    }

    @Test
    fun southern_and_western_places_get_their_references() {
        val placed = checkNotNull(withGps(plain, GeoFix(-33.8568, -151.2153, -2.0, 0L), temp))
        assertEquals("S", exif(placed).getAttribute(ExifInterface.TAG_GPS_LATITUDE_REF))
        assertEquals("W", exif(placed).getAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF))
        assertEquals(-2.0, exif(placed).getAltitude(0.0), 1e-3)
    }

    @Test
    fun removing_leaves_no_gps_tag_and_the_same_pixels() {
        val placed = checkNotNull(withGps(plain, fix, temp))
        val bare = checkNotNull(withoutGps(placed, temp))
        assertFalse(hasGpsTags(bare))
        assertFalse(exif(bare).getLatLong(FloatArray(2)))
        assertArrayEquals(scan(plain), scan(bare))
        // No GPS directory pointer either: the coordinates' bytes are gone from the file.
        assertNull(exif(bare).getAttribute(ExifInterface.TAG_GPS_LATITUDE))
    }

    @Test
    fun a_photo_without_a_place_is_shared_as_is() {
        assertTrue(withoutGps(plain, temp) === plain)
        assertNull(withGpsOf(plain, plain, temp))
    }

    @Test
    fun re_developed_photos_keep_their_place() {
        val placed = checkNotNull(withGps(plain, fix, temp))
        val copied = checkNotNull(withGpsOf(placed, plain, temp))
        for (tag in listOf(ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_ALTITUDE)) {
            assertEquals(exif(placed).getAttribute(tag), exif(copied).getAttribute(tag))
        }
    }
}
