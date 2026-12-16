// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.nativebridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FrameMetadataTest {
    @Test
    fun cfa_constants_map_to_core_names() {
        assertEquals(listOf("RGGB", "GRBG", "GBRG", "BGGR"), (0..3).map(::cfaName))
    }

    @Test(expected = IllegalStateException::class)
    fun unknown_cfa_is_rejected() {
        cfaName(5)
    }

    @Test
    fun noise_profile_planes_are_averaged() {
        assertEquals(listOf(2f, 0.2f), meanNoise(listOf(1.0 to 0.1, 3.0 to 0.3)))
        assertNull(meanNoise(emptyList()))
    }

    @Test
    fun lens_shading_map_keeps_camera2s_order_and_drops_a_broken_one() {
        val gains = FloatArray(16) { it + 1f }
        val meta = shadingMeta(columns = 2, rows = 2, gains = gains)!!
        assertEquals(listOf(2u, 2u), listOf(meta.width, meta.height))
        assertEquals(gains.toList(), meta.gains)
        assertNull("too few gains", shadingMeta(2, 2, FloatArray(15) { 1f }))
        assertNull("no map", shadingMeta(0, 0, FloatArray(0)))
    }
}
