// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.entities.processingrecord

import com.codeaiforge.calotype.entities.processingrecord.api.RecordSummary
import com.codeaiforge.calotype.entities.processingrecord.api.framesMergedText
import com.codeaiforge.calotype.entities.processingrecord.api.mergeFailedText
import com.codeaiforge.calotype.entities.processingrecord.api.processingText
import com.codeaiforge.calotype.entities.processingrecord.api.shutterText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RecordSummaryTest {
    // Trimmed from a record the Rust core wrote on the Redmi (field names are the contract).
    private val record =
        """
        {"pipeline_version":"0.6.1","frames_captured":12,"frames_merged":12,"exposure_ns":8333333,"iso":400,
         "steps":[
           {"name":"normalize","duration_ms":129.0,"params":{}},
           {"name":"reference_selection","duration_ms":35.0,"params":{"reference_index":3}},
           {"name":"merge","duration_ms":1208.0,"params":{"backend":"wgpu"}},
           {"name":"white_balance_ccm","duration_ms":0.2,"params":{"illuminant_source":"as_shot_neutral"}},
           {"name":"tone_global","duration_ms":24.0,"params":{"exposure_gain":1.4}}
         ],
         "ml_models":[],"generative":false,"device":"Xiaomi 24094RAD4G"}
        """.trimIndent()

    @Test
    fun reads_what_the_screens_show() {
        val s = RecordSummary.parse(record)!!
        assertEquals(12, s.framesMerged)
        assertEquals(3, s.referenceIndex)
        assertEquals("1/120 s", s.shutterText())
        assertEquals("1.4 s on device", s.processingText())
        assertFalse(s.learnedWhiteBalance)
        assertTrue(s.globalTone)
        assertFalse(s.generative)
    }

    @Test
    fun credentials_are_read_when_noted() {
        assertNull(RecordSummary.parse(record)!!.credentials)
        val signed = org.json.JSONObject(record).put("content_credentials", org.json.JSONObject().put("strong_box", true)).toString()
        assertEquals(RecordSummary.Credentials(strongBox = true), RecordSummary.parse(signed)!!.credentials)
    }

    /** Re-develop picks the reference as capture did: by the face and its eyes when the record says so (#129). */
    @Test
    fun a_reference_chosen_by_the_face_is_read() {
        assertFalse(RecordSummary.parse(record)!!.faceReference)
        val byFace = record.replace("\"reference_index\":3}", "\"reference_index\":3,\"sharpness_region\":\"face\"}")
        assertTrue(RecordSummary.parse(byFace)!!.faceReference)
    }

    /** Re-develop crops again by the recorded zoom (#71); whole-frame photos read as 1×. */
    @Test
    fun the_recorded_crop_zoom_is_read() {
        assertEquals(1f, RecordSummary.parse(record)!!.cropZoom)
        val crop =
            org.json.JSONObject(
                """{"name":"crop","duration_ms":3.0,"params":{"zoom":2.6,"rect":[923,1231,1154,1538],"upscaled":false}}"""
            )
        val zoomed = org.json.JSONObject(record).apply { getJSONArray("steps").put(crop) }.toString()
        assertEquals(2.6f, RecordSummary.parse(zoomed)!!.cropZoom)
    }

    /** #83: the core kept one frame because the burst could not be combined. */
    @Test
    fun a_failed_merge_reads_as_one_of_n() {
        val merged = RecordSummary.parse(record)!!
        assertNull(merged.mergeFailed)
        assertEquals("12 RAW", merged.framesMergedText())
        val fallback =
            """
            {"pipeline_version":"0.10.0","frames_captured":9,"frames_merged":1,"exposure_ns":8333333,"iso":400,
             "steps":[
               {"name":"merge_fallback","duration_ms":40.0,
                "params":{"merged":false,"reason":"mismatched_frames","reference_index":4}},
               {"name":"normalize","duration_ms":30.0,"params":{}}
             ],
             "ml_models":[],"generative":false,"device":"Xiaomi 24094RAD4G"}
            """.trimIndent()
        val s = RecordSummary.parse(fallback)!!
        assertEquals("mismatched_frames", s.mergeFailed)
        assertEquals(4, s.referenceIndex)
        assertEquals("1 of 9 (merge failed)", s.framesMergedText())
        assertEquals("The camera changed mode during the burst, so the frames did not match.", s.mergeFailedText())
        assertNull(merged.mergeFailedText())
        // A class this app does not know yet still reads as a failure, never as raw text.
        assertEquals("An internal error stopped the merge.", s.copy(mergeFailed = "gpu_lost").mergeFailedText())
    }

    @Test
    fun readsPortraitStep() {
        assertNull(RecordSummary.parse(record)!!.portraitFLook)
        assertNull(RecordSummary.parse(record)!!.portraitApplied)
        fun withStep(params: String): String {
            val step = org.json.JSONObject("""{"name":"portrait","duration_ms":5.0,"params":$params}""")
            return org.json.JSONObject(record).apply { getJSONArray("steps").put(step) }.toString()
        }
        val applied = RecordSummary.parse(withStep("""{"applied":true,"f_look":2.8,"coverage":0.2}"""))!!
        assertEquals(2.8f, applied.portraitFLook)
        assertEquals(true, applied.portraitApplied)
        assertNull(applied.portraitReason)
        val none = RecordSummary.parse(withStep("""{"applied":false,"reason":"no person found","f_look":2.8}"""))!!
        assertEquals(false, none.portraitApplied)
        assertEquals("no person found", none.portraitReason)
        assertEquals(2.8f, none.portraitFLook)
    }

    @Test
    fun anything_else_is_not_a_record() {
        assertNull(RecordSummary.parse("{}"))
        assertNull(RecordSummary.parse("not json"))
    }
}
