// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.viewfinder

import com.codeaiforge.calotype.pages.viewfinder.ui.modes
import org.junit.Assert.assertEquals
import org.junit.Test

/** #76: Night sits between Photo and Assist, and only on a phone whose gyroscope reports. */
class NightModeTest {
    @Test
    fun night_is_offered_only_with_a_gyroscope() {
        assertEquals(listOf("Photo", "Night", "Assist"), modes(gyroscope = true))
        assertEquals(listOf("Photo", "Assist"), modes(gyroscope = false))
    }

    @Test
    fun night_is_not_offered_on_the_front_camera() {
        assertEquals(listOf("Photo", "Assist"), modes(gyroscope = true, back = false))
    }
}
