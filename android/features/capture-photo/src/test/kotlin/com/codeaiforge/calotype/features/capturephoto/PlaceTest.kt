// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.capturephoto

import android.graphics.Bitmap
import android.media.ExifInterface
import com.codeaiforge.calotype.features.capturephoto.lib.MAX_FIX_AGE_MS
import com.codeaiforge.calotype.features.capturephoto.lib.isFresh
import com.codeaiforge.calotype.features.capturephoto.lib.withPlace
import com.codeaiforge.calotype.shared.lib.GeoFix
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** A place goes into the photo only when fresh, and only into its EXIF (ADR-0023). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlaceTest {
    private val ms = 1_000_000L
    private val now = 10_000_000L * ms

    @Test
    fun a_fix_up_to_two_minutes_old_is_used() {
        assertEquals(120_000L, MAX_FIX_AGE_MS)
        assertTrue(isFresh(now, now))
        assertTrue(isFresh(now - MAX_FIX_AGE_MS * ms, now))
        assertFalse(isFresh(now - (MAX_FIX_AGE_MS + 1) * ms, now))
        // A fix stamped after the shutter (clock oddities) is not trusted.
        assertFalse(isFresh(now + 5_000 * ms, now))
    }

    @Test
    fun the_place_goes_into_the_exif_and_never_into_the_record() {
        val jpeg =
            ByteArrayOutputStream().also {
                Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it)
            }
                .toByteArray()
        val record = """{"pipeline_version":"1","frames_merged":9,"steps":[],"generative":false,"mode":"photo"}"""
        val fix = GeoFix(40.626446, 22.948426, 5.0, 0L)

        val (placed, placedRecord) = withPlace(jpeg, record, fix, Files.createTempDirectory("place").toFile())

        assertEquals(record, placedRecord)
        for (word in listOf("40.6", "22.9", "gps", "lat", "lon", "location", "place")) {
            assertFalse("record mentions $word", placedRecord.lowercase().contains(word))
        }
        assertTrue(ExifInterface(ByteArrayInputStream(placed)).getLatLong(FloatArray(2)))
        val (unplaced, _) = withPlace(jpeg, record, null, Files.createTempDirectory("place").toFile())
        assertTrue(unplaced === jpeg)
    }
}
