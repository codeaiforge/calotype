// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.entities.lens

import com.codeaiforge.calotype.entities.lens.api.LensCalibration
import com.codeaiforge.calotype.entities.lens.api.LensCalibrations
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LensCalibrationsTest {
    @Test
    fun saves_reads_back_and_deletes_by_camera() {
        val store = LensCalibrations(Files.createTempDirectory("lens").toFile())
        val c = LensCalibration(k1 = -0.12f, k2 = 0.02f, bendBefore = 0.02f, bendAfter = 0.001f, calibratedAt = 42L)
        assertNull(store.get("2"))
        store.save("2", c)
        assertEquals(c, store.get("2"))
        assertNull(store.get("0"))
        assertNull(store.get(null))
        store.delete("2")
        assertNull(store.get("2"))
    }

    @Test
    fun a_calibration_that_did_not_straighten_is_not_used() {
        val store = LensCalibrations(Files.createTempDirectory("lens").toFile())
        // The phone's first fit, on a curved monitor.
        store.save("2", LensCalibration(k1 = 0.072f, k2 = -0.1f, bendBefore = 0.0022f, bendAfter = 0.0018f, calibratedAt = 1L))
        assertNull(store.get("2"))
    }
}
