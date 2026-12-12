// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.nativebridge

import android.os.PowerManager
import org.junit.Assert.assertEquals
import org.junit.Test

class DevelopPerformanceTest {
    @Test
    fun thermal_statuses_are_named_for_the_record() {
        assertEquals("none", thermalStatusName(PowerManager.THERMAL_STATUS_NONE))
        assertEquals("severe", thermalStatusName(PowerManager.THERMAL_STATUS_SEVERE))
        assertEquals("shutdown", thermalStatusName(PowerManager.THERMAL_STATUS_SHUTDOWN))
        assertEquals("unknown", thermalStatusName(null))
    }
}
