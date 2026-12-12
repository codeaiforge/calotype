// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** #97: the hand's motion before the shutter, from the gyroscope. */
class ManualExposureTest {
    private fun samples(count: Int, x: Float, y: Float, z: Float = 0f) = GyroSamples(
        LongArray(count) { it * 5_000_000L },
        FloatArray(count) { x },
        FloatArray(count) { y },
        FloatArray(count) { z }
    )

    @Test
    fun `mean rate is the speed across the lens in degrees per second`() {
        // 0.03 and 0.04 rad/s across the lens: 0.05 rad/s, 2.86 deg/s; spin about the lens ignored.
        val rate = meanRateDegPerS(samples(101, 0.03f, -0.04f, z = 1f), 0, 500_000_000)
        assertNotNull(rate)
        assertEquals(Math.toDegrees(0.05).toFloat(), rate!!, 1e-3f)
    }

    @Test
    fun `only samples in the window count`() {
        val g = samples(200, 0.01f, 0f)
        val all = meanRateDegPerS(g, 0, 1_000_000_000)
        assertEquals(Math.toDegrees(0.01).toFloat(), all!!, 1e-4f)
        // The window after the last sample holds none.
        assertNull(meanRateDegPerS(g, 2_000_000_000, 2_500_000_000))
    }

    @Test
    fun `too few samples say nothing`() {
        assertNull(meanRateDegPerS(samples(10, 0.1f, 0.1f), 0, 500_000_000))
    }
}
