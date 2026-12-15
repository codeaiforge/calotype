// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.entities.camerasession

import com.codeaiforge.calotype.entities.camerasession.api.nearestPortraitStop
import org.junit.Assert.assertEquals
import org.junit.Test

/** #78: a stored f-number outside the stops (a corrupted preference) is snapped, or falls back to f/2.8. */
class PortraitLookTest {
    @Test
    fun aStopStaysAsItIs() {
        for (stop in listOf(8f, 5.6f, 4f, 2.8f, 2f, 1.4f)) assertEquals(stop, nearestPortraitStop(stop), 0f)
    }

    @Test
    fun aValueOutsideTheStopsSnapsToTheNearest() {
        assertEquals(1.4f, nearestPortraitStop(0.1f), 0f)
        assertEquals(8f, nearestPortraitStop(64f), 0f)
        assertEquals(2f, nearestPortraitStop(2.2f), 0f)
        assertEquals(5.6f, nearestPortraitStop(5f), 0f)
    }

    @Test
    fun anUnusableValueIsTheDefault() {
        assertEquals(2.8f, nearestPortraitStop(null), 0f)
        assertEquals(2.8f, nearestPortraitStop(Float.NaN), 0f)
        assertEquals(2.8f, nearestPortraitStop(Float.POSITIVE_INFINITY), 0f)
        assertEquals(2.8f, nearestPortraitStop("abc".toFloatOrNull()), 0f)
    }
}
