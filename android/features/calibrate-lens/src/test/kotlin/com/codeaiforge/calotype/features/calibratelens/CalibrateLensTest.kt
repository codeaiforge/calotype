// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.calibratelens

import com.codeaiforge.calotype.features.calibratelens.api.CalibrateLens
import com.codeaiforge.calotype.features.calibratelens.api.ViewPoint
import org.junit.Assert.assertEquals
import org.junit.Test

class CalibrateLensTest {
    @Test
    fun sensor_points_turn_upright_like_the_photo() {
        // Sensor top-left; turned 90° clockwise it is the upright top-right.
        assertEquals(ViewPoint(1f, 0f), CalibrateLens.upright(0f, 0f, 90))
        assertEquals(ViewPoint(0f, 1f), CalibrateLens.upright(0f, 0f, 270))
        assertEquals(ViewPoint(1f, 1f), CalibrateLens.upright(0f, 0f, 180))
    }

    @Test
    fun areas_are_numbered_row_by_row() {
        val at = { x: Float, y: Float -> listOf(ViewPoint(x - 0.05f, y - 0.05f), ViewPoint(x + 0.05f, y + 0.05f)) }
        assertEquals(setOf(0), CalibrateLens.areasOf(at(0.1f, 0.1f)))
        assertEquals(setOf(2), CalibrateLens.areasOf(at(0.9f, 0.1f)))
        assertEquals(setOf(4), CalibrateLens.areasOf(at(0.5f, 0.5f)))
        assertEquals(setOf(8), CalibrateLens.areasOf(at(0.95f, 0.95f)))
    }

    @Test
    fun a_board_counts_for_every_area_its_corners_reach() {
        // Centred in the middle area, corners reaching into the top-left and bottom-right ones.
        val board = listOf(ViewPoint(0.3f, 0.3f), ViewPoint(0.7f, 0.3f), ViewPoint(0.7f, 0.7f), ViewPoint(0.3f, 0.7f))
        assertEquals(setOf(0, 2, 4, 6, 8), CalibrateLens.areasOf(board))
    }
}
