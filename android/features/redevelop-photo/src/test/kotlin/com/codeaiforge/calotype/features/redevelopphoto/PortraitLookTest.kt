// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.redevelopphoto

import com.codeaiforge.calotype.entities.processingrecord.api.RecordSummary
import com.codeaiforge.calotype.features.redevelopphoto.api.portraitLookOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PortraitLookTest {
    private fun record(portrait: String?) =
        """
        {"frames_captured":1,"frames_merged":1,"exposure_ns":1000000,"iso":100,"generative":false,
         "steps":[${portrait?.let { """{"name":"portrait","duration_ms":1.0,"params":$it}""" }.orEmpty()}]}
        """.trimIndent()

    @Test
    fun redevelopReadsFLookFromRecord() {
        assertNull(portraitLookOf(RecordSummary.parse(record(null))))
        assertNull(portraitLookOf(null))
        assertEquals(2.8f, portraitLookOf(RecordSummary.parse(record("""{"applied":true,"f_look":2.8}"""))))
    }
}
