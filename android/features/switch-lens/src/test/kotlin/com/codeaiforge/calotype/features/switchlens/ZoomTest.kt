// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.switchlens

import com.codeaiforge.calotype.features.switchlens.api.Zoom
import com.codeaiforge.calotype.features.switchlens.api.ZoomLens
import com.codeaiforge.calotype.features.switchlens.api.ZoomStop
import com.codeaiforge.calotype.features.switchlens.api.honestyText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ZoomTest {
    private val wide = ZoomLens("2", 0.66f)
    private val main = ZoomLens("0", 1f)
    private val lenses = listOf(main, wide)

    @Test
    fun the_ultra_wide_is_used_up_to_halfway_to_the_main_camera_both_ways() {
        assertEquals(ZoomStop(wide, 1f), Zoom.stop(0.66f, lenses))
        assertEquals(ZoomStop(wide, 1f), Zoom.stop(0.8f, lenses))
        assertEquals(ZoomStop(main, 1f), Zoom.stop(0.84f, lenses))
        assertEquals(ZoomStop(main, 1f), Zoom.stop(1f, lenses))
    }

    @Test
    fun the_main_camera_crops_to_a_tenth_up_to_5x() {
        assertEquals(ZoomStop(main, 2.6f), Zoom.stop(2.63f, lenses))
        assertEquals(2.6f, Zoom.stop(2.63f, lenses)!!.value)
        assertEquals(ZoomStop(main, 5f), Zoom.stop(9f, lenses))
        assertEquals(ZoomStop(main, 1.5f), Zoom.stop(1.5f, listOf(main)))
        assertNull(Zoom.stop(2f, emptyList()))
    }

    @Test
    fun labels_match_the_lens_switcher() {
        assertEquals("0.6×", Zoom.label(0.66f))
        assertEquals("1×", Zoom.label(1f))
        assertEquals("2×", Zoom.label(2f))
        assertEquals("2.6×", Zoom.label(2.6f))
    }

    /** #98 / ADR-0008: the note says what the crop keeps; it never claims added detail. */
    @Test
    fun the_note_names_the_crop_size() {
        assertEquals(1.78f, Zoom.megapixels(12_000_000L, 2.6f), 0.01f)
        assertEquals("2.6× · past 2×: a 1.8 MP crop, less real detail", honestyText(2.6f, 12_000_000L))
        assertEquals("2.6× · past 2×: a digital crop, less real detail", honestyText(2.6f, null))
    }
}
