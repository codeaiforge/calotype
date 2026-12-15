// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.capturephoto

import com.codeaiforge.calotype.entities.processingrecord.api.CaptureMode
import com.codeaiforge.calotype.features.capturephoto.lib.recordMode
import org.junit.Assert.assertEquals
import org.junit.Test

/** #78: one capture serves Photo and Portrait, so the shot's own f-number decides what the record names. */
class RecordModeTest {
    @Test
    fun aShotWithAnFNumberIsPortrait() {
        assertEquals(CaptureMode.Portrait, recordMode(CaptureMode.Photo, 2.8f))
        assertEquals(CaptureMode.Portrait, recordMode(CaptureMode.Night, 2.8f))
    }

    @Test
    fun aShotWithoutOneKeepsTheBaseMode() {
        assertEquals(CaptureMode.Photo, recordMode(CaptureMode.Photo, null))
        assertEquals(CaptureMode.Night, recordMode(CaptureMode.Night, null))
    }
}
