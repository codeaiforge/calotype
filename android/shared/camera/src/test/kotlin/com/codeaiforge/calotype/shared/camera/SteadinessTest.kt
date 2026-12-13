// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SteadinessTest {
    private val focal = 2770f
    private val ms70 = 70_000_000L

    @Test
    fun noGyroscopeNoFill() = assertNull(steadinessFill(null, ms70, focal, false))

    @Test
    fun stillHandIsFull() = assertEquals(1f, steadinessFill(0f, ms70, focal, false)!!, 0f)

    @Test
    fun atTheBudgetIsFullAndAtThreeBudgetsEmpty() {
        // blur = rad(rate) * focal * exposure; 6 px at 70 ms needs 1.77 deg/s without OIS (4.4 with).
        val atBudget = Math.toDegrees(6.0 / (focal * 0.07)).toFloat()
        assertEquals(1f, steadinessFill(atBudget * 0.99f, ms70, focal, false)!!, 0f)
        assertEquals(0f, steadinessFill(atBudget * 3f, ms70, focal, false)!!, 1e-3f)
        assertEquals(0.5f, steadinessFill(atBudget * 2f, ms70, focal, false)!!, 1e-3f)
    }

    @Test
    fun oisAllowsMoreMotionAndShorterFramesToo() {
        val rate = 2f
        assertTrue(steadinessFill(rate, ms70, focal, true)!! > steadinessFill(rate, ms70, focal, false)!!)
        assertTrue(steadinessFill(rate, 10_000_000L, focal, false)!! > steadinessFill(rate, ms70, focal, false)!!)
    }
}
