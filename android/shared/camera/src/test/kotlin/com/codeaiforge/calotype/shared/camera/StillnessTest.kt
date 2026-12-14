// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.camera

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #76: the settle wait before a Night sequence. */
class StillnessTest {
    private val now = 10_000_000_000L

    /** 200 Hz samples over the last 0.6 s, each turning at [rateAt] deg/s (by its age in ns) about x. */
    private fun samples(rateAt: (Long) -> Double): GyroSamples {
        val times = LongArray(120) { now - 600_000_000L + it * 5_000_000L }
        return GyroSamples(
            times,
            FloatArray(times.size) { Math.toRadians(rateAt(now - times[it])).toFloat() },
            FloatArray(times.size),
            FloatArray(times.size)
        )
    }

    @Test
    fun only_samples_after_the_press_count() {
        // Still for 0.6 s, but pressed 0.2 s ago: the press's shake may not have reached the ring yet.
        assertFalse(stillFor(samples { 0.1 }, 0.25f, 500_000_000L, now, sinceNs = now - 200_000_000L))
        assertTrue(stillFor(samples { 0.1 }, 0.25f, 500_000_000L, now, sinceNs = now - 500_000_000L))
    }

    @Test
    fun still_when_under_threshold_for_hold() {
        assertTrue(stillFor(samples { 0.1 }, 0.25f, 500_000_000L, now))
        assertFalse(
            "a jolt 0.2 s ago",
            stillFor(samples { age -> if (age in 190_000_000L..210_000_000L) 0.3 else 0.1 }, 0.25f, 500_000_000L, now)
        )
        assertTrue("the threshold itself is still", stillFor(samples { 0.25 }, 0.25f, 500_000_000L, now))
        assertFalse("no samples in the hold: not known to be still", stillFor(samples { 0.1 }, 0.25f, 500_000_000L, now + 1_000_000_000L))
        assertTrue(
            "a jolt before the hold window is forgotten",
            stillFor(samples { age -> if (age > 550_000_000L) 3.0 else 0.1 }, 0.25f, 500_000_000L, now)
        )
    }
}
