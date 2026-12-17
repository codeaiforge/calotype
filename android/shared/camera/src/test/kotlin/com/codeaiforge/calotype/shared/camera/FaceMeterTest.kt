// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceMeterTest {
    private val face = Region(1000, 1000, 1400, 1400)

    @Test
    fun the_largest_face_is_metered() {
        val m = FaceMeter()
        assertTrue(m.update(listOf(Region(0, 0, 100, 100), face)))
        assertEquals(face, m.region)
    }

    @Test
    fun a_small_jitter_keeps_the_region() {
        val m = FaceMeter()
        m.update(listOf(face))
        assertFalse(m.update(listOf(Region(1040, 1030, 1450, 1420))))
        assertEquals(face, m.region)
    }

    @Test
    fun a_face_that_moved_or_grew_is_followed() {
        val m = FaceMeter()
        m.update(listOf(face))
        val moved = Region(1200, 1000, 1600, 1400)
        assertTrue(m.update(listOf(moved)))
        assertEquals(moved, m.region)
        val closer = Region(1100, 900, 1700, 1500)
        assertTrue(m.update(listOf(closer)))
        assertEquals(closer, m.region)
    }

    @Test
    fun a_face_missing_for_a_few_frames_is_kept_then_let_go() {
        val m = FaceMeter()
        m.update(listOf(face))
        repeat(FaceMeter.LOST_AFTER - 1) { assertFalse(m.update(emptyList())) }
        assertEquals(face, m.region)
        assertTrue(m.update(emptyList()))
        assertNull(m.region)
        assertFalse(m.update(emptyList()))
    }

    @Test
    fun reset_forgets_the_face() {
        val m = FaceMeter()
        m.update(listOf(face))
        m.reset()
        assertNull(m.region)
    }
}
