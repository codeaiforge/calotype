// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.sharewithcredentials

import com.codeaiforge.calotype.features.sharewithcredentials.api.ShareOptions
import com.codeaiforge.calotype.features.sharewithcredentials.lib.hasCredentials
import com.codeaiforge.calotype.features.sharewithcredentials.lib.withoutCredentials
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JpegCredentialsTest {
    private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

    private fun segment(marker: Int, payload: ByteArray): ByteArray {
        val length = payload.size + 2
        return bytes(0xFF, marker, length shr 8, length and 0xFF) + payload
    }

    private val soi = bytes(0xFF, 0xD8)
    private val exif = segment(0xE1, "Exif\u0000\u0000tiff".toByteArray())
    private val c2pa = segment(0xEB, "JP\u0000\u0001jumbf-manifest".toByteArray())
    private val otherApp11 = segment(0xEB, "XYnot-c2pa".toByteArray())
    private val scan = segment(0xDA, bytes(1, 2, 3)) + bytes(0x12, 0xFF, 0x00, 0xEB, 0x34, 0xFF, 0xD9)

    @Test
    fun strips_only_the_c2pa_segments_and_keeps_every_other_byte() {
        val signed = soi + exif + c2pa + c2pa + otherApp11 + scan
        assertTrue(hasCredentials(signed))
        val plain = withoutCredentials(signed)
        assertArrayEquals(soi + exif + otherApp11 + scan, plain)
        assertFalse(hasCredentials(plain))
    }

    @Test
    fun a_jpeg_without_credentials_or_not_a_jpeg_comes_back_as_is() {
        val plain = soi + exif + scan
        assertTrue(withoutCredentials(plain) === plain)
        val junk = bytes(1, 2, 3, 4, 5)
        assertTrue(withoutCredentials(junk) === junk)
        // A segment running past the end: not parsed, not changed.
        val cut = soi + c2pa.copyOf(c2pa.size - 3)
        assertTrue(withoutCredentials(cut) === cut)
    }

    @Test
    fun heic_and_the_record_exclude_each_other() {
        val heic = ShareOptions().withHeic(true)
        assertEquals(ShareOptions(heic = true, attachRecord = false), heic)
        assertEquals(ShareOptions(heic = false, attachRecord = true), heic.withRecord(true))
        assertEquals(ShareOptions(heic = false, attachRecord = false), ShareOptions().withRecord(false))
    }
}
