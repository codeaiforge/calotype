// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.capturephoto

import com.codeaiforge.calotype.entities.processingrecord.api.RecordSummary
import com.codeaiforge.calotype.features.capturephoto.lib.noPersonFound
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PortraitNoteTest {
    private fun record(portrait: String?) =
        """
        {"frames_captured":1,"frames_merged":1,"exposure_ns":1000000,"iso":100,"generative":false,
         "steps":[${portrait?.let { """{"name":"portrait","duration_ms":1.0,"params":$it}""" }.orEmpty()}]}
        """.trimIndent()

    private fun noPerson(portrait: String?) = noPersonFound(RecordSummary.parse(record(portrait)))

    @Test
    fun noPersonOnlyForNoPersonFound() {
        assertTrue(noPerson("""{"applied":false,"reason":"no person found","f_look":2.8}"""))
        assertFalse(noPerson("""{"applied":true,"f_look":2.8}"""))
        assertFalse(noPerson(null))
        assertFalse(noPersonFound(null))
    }

    @Test
    fun fallbackWithoutMaskShowsNoPersonMessageFalse() {
        assertFalse(noPerson("""{"applied":false,"reason":"no person mask","f_look":2.8}"""))
    }
}
