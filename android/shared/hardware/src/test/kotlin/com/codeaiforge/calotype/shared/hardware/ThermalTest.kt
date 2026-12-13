// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.hardware

import android.os.PowerManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThermalTest {
    @Test
    fun a_cool_or_lightly_warm_phone_takes_all_twelve_frames() {
        assertEquals(12, framesForThermalStatus(PowerManager.THERMAL_STATUS_NONE))
        assertEquals(12, framesForThermalStatus(PowerManager.THERMAL_STATUS_LIGHT))
        assertEquals(12, framesForThermalStatus(-1))
    }

    @Test
    fun a_hotter_phone_takes_fewer_frames() {
        assertEquals(8, framesForThermalStatus(PowerManager.THERMAL_STATUS_MODERATE))
        assertEquals(6, framesForThermalStatus(PowerManager.THERMAL_STATUS_SEVERE))
        assertEquals(4, framesForThermalStatus(PowerManager.THERMAL_STATUS_CRITICAL))
        assertEquals(4, framesForThermalStatus(PowerManager.THERMAL_STATUS_EMERGENCY))
        assertEquals(4, framesForThermalStatus(PowerManager.THERMAL_STATUS_SHUTDOWN))
    }

    @Test
    fun the_cap_never_rises_with_the_heat_and_keeps_enough_frames_to_merge() {
        val caps = (PowerManager.THERMAL_STATUS_NONE..PowerManager.THERMAL_STATUS_SHUTDOWN).map(::framesForThermalStatus)
        assertEquals(caps.sortedDescending(), caps)
        assertTrue(caps.all { it in FEWEST_FRAMES..FULL_FRAMES })
    }
}
