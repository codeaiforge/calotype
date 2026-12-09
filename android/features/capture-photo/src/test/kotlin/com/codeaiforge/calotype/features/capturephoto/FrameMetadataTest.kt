// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.capturephoto

import com.codeaiforge.calotype.features.capturephoto.data.cfaName
import com.codeaiforge.calotype.features.capturephoto.data.meanNoise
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
}
