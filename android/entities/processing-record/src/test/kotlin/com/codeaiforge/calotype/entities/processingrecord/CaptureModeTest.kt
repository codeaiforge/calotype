// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.entities.processingrecord

import com.codeaiforge.calotype.entities.processingrecord.api.CaptureMode
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CaptureModeTest {
    private val record = """{"pipeline_version":"0.9.0","frames_merged":4,"steps":[],"generative":false}"""

    @Test
    fun the_mode_written_is_the_mode_read_and_the_record_keeps_the_rest() {
        val written = CaptureMode.Assist.writeInto(record)
        assertEquals(CaptureMode.Assist, CaptureMode.of(written))
        assertEquals(4, JSONObject(written).getInt("frames_merged"))
        assertFalse(JSONObject(written).getBoolean("generative"))
        assertEquals(CaptureMode.Photo, CaptureMode.of(CaptureMode.Photo.writeInto(record)))
    }

    @Test
    fun records_from_before_and_unknown_text_read_as_photo() {
        assertEquals(CaptureMode.Photo, CaptureMode.of(record))
        assertEquals(CaptureMode.Photo, CaptureMode.of("""{"capture_mode":"panorama"}"""))
        assertEquals(CaptureMode.Photo, CaptureMode.of("not json"))
    }

    @Test
    fun a_night_record_reads_as_night() {
        assertEquals(CaptureMode.Night, CaptureMode.of("""{"capture_mode":"night"}"""))
        assertEquals(CaptureMode.Night, CaptureMode.of(CaptureMode.Night.writeInto(record)))
    }

    @Test
    fun portraitModeRoundTrips() {
        assertEquals(CaptureMode.Portrait, CaptureMode.of(CaptureMode.Portrait.writeInto(record)))
        assertEquals(CaptureMode.Portrait, CaptureMode.of("""{"capture_mode":"portrait"}"""))
    }
}
