// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.lib

import kotlin.math.PI
import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceRollTest {
    @Test
    fun upright_phone_is_level() = assertEquals(0f, rollFromGravity(0f, 9.81f), 1e-6f)

    @Test
    fun right_edge_down_is_positive() {
        assertEquals((PI / 4).toFloat(), rollFromGravity(6.94f, 6.94f), 1e-4f)
        assertEquals((PI / 2).toFloat(), rollFromGravity(9.81f, 0f), 1e-4f)
    }
}
