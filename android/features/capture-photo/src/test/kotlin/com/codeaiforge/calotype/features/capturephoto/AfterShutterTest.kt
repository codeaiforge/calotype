// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.capturephoto

import com.codeaiforge.calotype.features.capturephoto.api.CaptureStatus
import com.codeaiforge.calotype.features.capturephoto.api.DevelopPhase
import com.codeaiforge.calotype.features.capturephoto.api.PhaseEnds
import com.codeaiforge.calotype.features.capturephoto.api.progressAt
import com.codeaiforge.calotype.features.capturephoto.lib.DEVELOP_RESERVE_MB
import com.codeaiforge.calotype.features.capturephoto.lib.nextShotFits
import com.codeaiforge.calotype.shared.hardware.FreeMemory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Figma screen 7: the processing card's progress, and when the next shot may be taken (ADR-0031). */
@RunWith(RobolectricTestRunner::class)
class AfterShutterTest {
    private val record =
        """{"steps":[
            {"name":"normalize","duration_ms":100},{"name":"reference_selection","duration_ms":50},
            {"name":"align","duration_ms":1450},{"name":"merge","duration_ms":1200},
            {"name":"demosaic","duration_ms":100},{"name":"white_balance_ccm","duration_ms":0},
            {"name":"highlights","duration_ms":50},{"name":"tone_global","duration_ms":30},
            {"name":"encode","duration_ms":300},{"name":"jpeg","duration_ms":720}
        ]}"""

    @Test
    fun phase_ends_come_from_the_last_record_scaled_to_the_measured_develop() {
        assertEquals(listOf(1_600L, 2_800L, 2_950L, 4_000L), PhaseEnds.of(record, 4_000).ms)
        // Measured 10 % longer than the steps add up to (the FFI and the hint session).
        assertEquals(listOf(1_760L, 3_080L, 3_245L, 4_400L), PhaseEnds.of(record, 4_400).ms)
    }

    private fun working(merged: Boolean, step: String = "Developing") = CaptureStatus.Working(
        step,
        since = 1_000,
        frames = 9,
        merged = merged,
        expected = PhaseEnds(listOf(1_600L, 2_800L, 2_950L, 4_000L))
    )

    @Test
    fun progress_follows_the_clock_but_never_passes_the_merge_signal() {
        val early = progressAt(working(merged = false), now = 1_800)
        assertEquals(DevelopPhase.Align, early.phase)
        assertEquals(800L, early.elapsedMs)
        assertEquals(0.2f, early.fraction, 1e-6f)
        assertEquals(9, early.frames)
        // Slower than last time: held at Merge until the core says it has merged.
        val late = progressAt(working(merged = false), now = 4_500)
        assertEquals(DevelopPhase.Merge, late.phase)
        assertEquals(0.7f, late.fraction, 1e-6f)
        // Faster than last time: the signal moves it on.
        val fast = progressAt(working(merged = true), now = 3_000)
        assertEquals(DevelopPhase.Colour, fast.phase)
        assertEquals(0.7f, fast.fraction, 1e-6f)
        assertEquals(DevelopPhase.Tone, progressAt(working(merged = true), now = 4_500).phase)
        // Never shown complete before the photo is saved.
        assertEquals(0.95f, progressAt(working(merged = true), now = 60_000).fraction, 1e-6f)
    }

    @Test
    fun copying_the_frames_shows_no_progress_yet() {
        val copying = progressAt(working(merged = false, step = "Copying frames"), now = 1_300)
        assertEquals(0L, copying.elapsedMs)
        assertEquals(0f, copying.fraction)
        assertEquals(DevelopPhase.Align, copying.phase)
    }

    @Test
    fun the_next_shot_waits_only_while_a_photo_develops_and_memory_is_short() {
        val plenty = FreeMemory(availableMb = 3_000, thresholdMb = 300, low = false)
        val short = FreeMemory(availableMb = 300 + DEVELOP_RESERVE_MB - 1, thresholdMb = 300, low = false)
        val justEnough = short.copy(availableMb = 300 + DEVELOP_RESERVE_MB)
        assertTrue(nextShotFits(pending = 0, short))
        assertTrue(nextShotFits(pending = 1, plenty))
        assertTrue(nextShotFits(pending = 1, justEnough))
        assertFalse(nextShotFits(pending = 1, short))
        assertFalse(nextShotFits(pending = 1, plenty.copy(low = true)))
    }
}
