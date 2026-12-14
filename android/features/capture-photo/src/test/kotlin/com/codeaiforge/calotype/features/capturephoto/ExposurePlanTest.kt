// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.capturephoto

import com.codeaiforge.calotype.features.capturephoto.lib.applied
import com.codeaiforge.calotype.features.capturephoto.lib.exposureLine
import com.codeaiforge.calotype.features.capturephoto.lib.measured
import com.codeaiforge.calotype.features.capturephoto.lib.sceneOf
import com.codeaiforge.calotype.shared.camera.ExposureNow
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
            rule = "dim, steady: longest frames the motion allows",
            tripod = false,
            stoppedAfter = null
        )

    @Test
    fun `a ring fallback is never a tripod shot`() {
        val tripod = afterPress.copy(tripod = true, rule = "night, tripod: 12 frames in the 16 s budget")
        assertFalse(applied(tripod, afterPressOn = true, manual = false).tripod)
    }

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
    fun `the record takes the frames' own exposure, ISO and count`() {
        val same = measured(afterPress, List(12) { 140_500_000L }, List(12) { 3010 })
        assertEquals(afterPress.rule, same.rule)
        assertEquals(140_500_000uL, same.exposureNs)
        assertEquals(3010u, same.iso)

        val fewer = measured(afterPress, listOf(100_000_000L, 100_000_000L, null), listOf(4000, 4000, null))
        assertEquals(3u.toUByte(), fewer.frames)
        assertEquals(100_000_000uL, fewer.exposureNs)
        assertTrue(fewer.rule, "differs from the plan: got 100.0 ms at ISO 4000, got 3 of 12 frames" in fewer.rule)

        val unknown = measured(afterPress, List(12) { null }, List(12) { null })
        assertEquals(afterPress.exposureNs, unknown.exposureNs)
        assertTrue(unknown.rule, "frames' exposure unknown" in unknown.rule)
    }

    @Test
    fun `an unknown frame time reads as not dim`() {
        val now =
            ExposureNow(
                exposureNs = 70_000_000,
                iso = 6000,
                frameDurationNs = null,
                oisOn = true,
                focalPx = 2770f,
                isoMin = 50,
                exposureMaxNs = 16_000_000_000,
                manual = true
            )
        assertEquals(ULong.MAX_VALUE / 2u, sceneOf(now, 1f).frameTimeNs)
        assertEquals(70_000_000uL, sceneOf(now.copy(frameDurationNs = 70_000_000), 1f).frameTimeNs)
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
