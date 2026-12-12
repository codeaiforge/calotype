// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.capturephoto

import com.codeaiforge.calotype.features.capturephoto.lib.applied
import com.codeaiforge.calotype.features.capturephoto.lib.exposureLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.calotype_ffi.BurstExposurePlan

/** #97: what is done with the exposure rule's choice, and its debug line. */
class ExposurePlanTest {
    private val afterPress =
        BurstExposurePlan(
            afterPress = true,
            exposureNs = 140_000_000u,
            iso = 3000u,
            frames = 12u,
            aeExposureNs = 70_000_000u,
            aeIso = 6000u,
            motionDegS = 1.8f,
            oisOn = true,
            predictedBlurPx = 5.0f,
            predictedNoiseRatio = 0.71f,
            rule = "dim, steady: longest frames the motion allows"
        )

    @Test
    fun `the plan is followed when the switch is on and the camera takes manual exposures`() {
        assertEquals(afterPress, applied(afterPress, afterPressOn = true, manual = true))
    }

    @Test
    fun `switched off, the ring at the camera's exposure is recorded with the rule's wish`() {
        val ring = applied(afterPress, afterPressOn = false, manual = true)
        assertFalse(ring.afterPress)
        assertEquals(70_000_000uL, ring.exposureNs)
        assertEquals(6000u, ring.iso)
        assertEquals(1f, ring.predictedNoiseRatio)
        assertEquals(2.5f, ring.predictedBlurPx, 1e-4f)
        assertTrue(ring.rule, ring.rule.startsWith("switched off (rule: dim, steady"))
        assertTrue(ring.rule, "140 ms at ISO 3000" in ring.rule)
        assertTrue(applied(afterPress, afterPressOn = true, manual = false).rule.startsWith("no manual exposure"))
    }

    @Test
    fun `a ring plan stays as it is`() {
        val ring = afterPress.copy(afterPress = false, exposureNs = 70_000_000u, iso = 6000u, rule = "not dim")
        assertEquals(ring, applied(ring, afterPressOn = false, manual = false))
    }

    @Test
    fun `one debug line says source, motion, exposures and the prediction`() {
        assertEquals(
            "burst source=after_press motion=1.80deg/s ois=on ae=70.0ms/ISO6000 chosen=140.0ms/ISO3000 frames=12 " +
                "blur_px=5.0 noise=0.71 rule=dim, steady: longest frames the motion allows",
            exposureLine(afterPress)
        )
        assertTrue("motion=? " in exposureLine(afterPress.copy(motionDegS = null)))
    }
}
