// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.capturephoto

import com.codeaiforge.calotype.features.capturephoto.lib.blurLine
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BlurLogTest {
    // The fields the core writes in reference_selection (#100).
    private val record =
        JSONObject(
            """
            {"frames_captured":4,"iso":800,"exposure_ns":33000000,"ois_frames":4,"steps":[
              {"name":"reference_selection","params":{"reference_index":1,"sharpness":[0.9,1.0,0.4,0.95],
               "predicted_blur_px":[1.2,0.8,14.5,null],"dropped_frames":[2],"merged_frames":[0,1,3]}}]}
            """.trimIndent()
        )

    @Test
    fun lists_each_frame_with_its_age_blur_sharpness_and_role() {
        assertEquals(
            "burst P1 iso=800 exposure_ms=33.00 ois_frames=4 reference=1 frames " +
                "0:120:1.200:0.900:M 1:87:0.800:1.000:R 2:53:14.500:0.400:D 3:20:?:0.950:M",
            blurLine("P1", record, listOf(120.0, 87.0, 53.0, 20.0))
        )
    }

    @Test
    fun unknown_timing_is_marked() {
        val line = blurLine("P2", record, null)
        assertEquals("0:?:1.200:0.900:M", line.substringAfter("frames ").substringBefore(" "))
    }
}
