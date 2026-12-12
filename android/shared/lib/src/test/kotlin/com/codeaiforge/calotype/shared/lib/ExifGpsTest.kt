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

    /**
     * The core writes only an EXIF Orientation segment (calotype-ffi `with_orientation`, #93): the
     * platform reads it, and adding or removing the place keeps it, so the photo stays upright.
     */
    @Test
    fun the_cores_orientation_tag_is_read_and_survives_the_place() {
        val app1 =
            intArrayOf(
                0xFF, 0xE1, 0x00, 0x22, 'E'.code, 'x'.code, 'i'.code, 'f'.code, 0, 0,
                'M'.code, 'M'.code, 0x00, 0x2A, 0x00, 0x00, 0x00, 0x08, 0x00, 0x01,
                0x01, 0x12, 0x00, 0x03, 0x00, 0x00, 0x00, 0x01, 0x00, 0x06, 0x00, 0x00,
                0x00, 0x00, 0x00, 0x00
            ).map { it.toByte() }.toByteArray()
        // After SOI and the JFIF segment, as the core places it.
        val jfif = plain[2] == 0xFF.toByte() && plain[3] == 0xE0.toByte()
        val at = if (jfif) 4 + ((plain[4].toInt() and 0xFF) shl 8 or (plain[5].toInt() and 0xFF)) else 2
        val tagged = plain.copyOfRange(0, at) + app1 + plain.copyOfRange(at, plain.size)
        val upright = ExifInterface.ORIENTATION_ROTATE_90
        assertEquals(upright, exif(tagged).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0))
        val placed = checkNotNull(withGps(tagged, fix, temp))
        assertEquals(upright, exif(placed).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0))
        assertEquals(upright, exif(checkNotNull(withoutGps(placed, temp))).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0))
        assertArrayEquals(scan(plain), scan(placed))
    }

    /**
     * An Ultra HDR JPEG as the core writes it (`ultra_hdr.jpg`: calotype-ffi's develop of a
     * synthetic 96 × 64 burst with a clipped lamp, EXIF Orientation 6, ADR-0034): adding and
     * removing the place rewrites the EXIF before the MPF segment, so its offset still finds the
     * gain map appended after the photo, and the gain map XMP stays.
     */
    @Test
    fun the_ultra_hdr_gain_map_survives_the_place() {
        val ultraHdr = checkNotNull(javaClass.getResourceAsStream("/ultra_hdr.jpg")).use { it.readBytes() }
        val gainMap = checkNotNull(gainMap(ultraHdr))
        val placed = checkNotNull(withGps(ultraHdr, fix, temp))
        assertTrue(hasReadableGps(placed))
        assertArrayEquals(gainMap, gainMap(placed))
        assertTrue(String(placed, Charsets.ISO_8859_1).contains("Item:Semantic=\"GainMap\""))
        val bare = checkNotNull(withoutGps(placed, temp))
        assertFalse(hasGpsTags(bare))
        assertArrayEquals(gainMap, gainMap(bare))
        assertArrayEquals(scan(ultraHdr), scan(bare))
    }

    /** The second image an MPF (APP2 "MPF\0", big-endian) directory points at, or null. */
    private fun gainMap(jpeg: ByteArray): ByteArray? {
        fun u16(i: Int) = (jpeg[i].toInt() and 0xFF) shl 8 or (jpeg[i + 1].toInt() and 0xFF)
        fun u32(i: Int) = (u16(i).toLong() shl 16 or u16(i + 2).toLong()).toInt()
        var at = 2
        while (at + 4 < jpeg.size && jpeg[at] == 0xFF.toByte() && jpeg[at + 1] != 0xDA.toByte()) {
            val isMpf = jpeg[at + 1] == 0xE2.toByte() && String(jpeg, at + 4, 4, Charsets.ISO_8859_1) == "MPF\u0000"
            if (isMpf) {
                val tiff = at + 8
                val ifd = tiff + u32(tiff + 4)
                val entry = (0 until u16(ifd)).map { ifd + 2 + 12 * it }.first { u16(it) == 0xB002 }
                val second = tiff + u32(entry + 8) + 16
                val start = tiff + u32(second + 8)
                return jpeg.copyOfRange(start, start + u32(second + 4))
            }
            at += 2 + u16(at + 2)
        }
        return null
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
