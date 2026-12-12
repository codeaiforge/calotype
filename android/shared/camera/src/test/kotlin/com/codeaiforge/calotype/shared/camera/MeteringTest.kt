// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.camera

import org.junit.Assert.assertEquals
import org.junit.Test

class MeteringTest {
    private fun assertPoint(expected: PreviewPoint, actual: PreviewPoint) {
        assertEquals(expected.x, actual.x, 1e-4f)
        assertEquals(expected.y, actual.y, 1e-4f)
    }

    /** The 390 × 500 dp viewfinder over a 3:4 portrait image: 4 % of the height is cropped. */
    private val view = 390f / 500f

    @Test
    fun the_centre_is_the_centre_on_every_camera() {
        for (orientation in listOf(0, 90, 180, 270)) {
            for (mirrored in listOf(false, true)) {
                assertPoint(PreviewPoint.Centre, viewToSensor(PreviewPoint.Centre, view, 0.75f, orientation, mirrored))
            }
        }
    }

    @Test
    fun back_camera_at_90_degrees_turns_the_view_back_to_the_sensor() {
        // Top-left of the upright view is the sensor's bottom-left (the image is turned clockwise).
        val p = viewToSensor(PreviewPoint(0f, 0f), 0.75f, 0.75f, 90, mirrored = false)
        assertPoint(PreviewPoint(0f, 1f), p)
        // The view's right edge is the sensor's top row.
        assertPoint(PreviewPoint(0.5f, 0f), viewToSensor(PreviewPoint(1f, 0.5f), 0.75f, 0.75f, 90, mirrored = false))
        // The view's bottom edge is the sensor's right column.
        assertPoint(PreviewPoint(1f, 0.5f), viewToSensor(PreviewPoint(0.5f, 1f), 0.75f, 0.75f, 90, mirrored = false))
    }

    @Test
    fun front_camera_undoes_the_mirror_before_the_270_degree_turn() {
        // Mirrored, the view's right edge is the upright image's left edge: the sensor's top row
        // after a 270° turn. Unmirrored it would be the bottom row.
        assertPoint(PreviewPoint(0.5f, 0f), viewToSensor(PreviewPoint(1f, 0.5f), 0.75f, 0.75f, 270, mirrored = true))
        assertPoint(PreviewPoint(0.5f, 1f), viewToSensor(PreviewPoint(1f, 0.5f), 0.75f, 0.75f, 270, mirrored = false))
    }

    @Test
    fun the_crop_to_fill_is_undone() {
        // The view is wider than the image: its top edge is 2 % into the image.
        val p = viewToSensor(PreviewPoint(0.5f, 0f), view, 0.75f, 0, mirrored = false)
        assertPoint(PreviewPoint(0.5f, 0.5f - 0.5f * 0.75f / view), p)
    }

    @Test
    fun the_region_is_a_square_inside_what_the_preview_shows() {
        val array = Region(0, 0, 4000, 3000)
        val centre = meteringRegion(PreviewPoint.Centre, array, 4f / 3)
        assertEquals(420, centre.width)
        assertEquals(420, centre.height)
        assertEquals(2000, (centre.left + centre.right) / 2)
        // A corner tap stays inside the array.
        val corner = meteringRegion(PreviewPoint(1f, 0f), array, 4f / 3)
        assertEquals(Region(3580, 0, 4000, 420), corner)
        // A 16:9 array with a 4:3 preview: only its centre 4:3 is seen.
        val wide = meteringRegion(PreviewPoint(0f, 0.5f), Region(0, 0, 4000, 2250), 4f / 3)
        assertEquals(500, wide.left)
        // Zoom: the crop region moves the region with it.
        val zoomed = meteringRegion(PreviewPoint.Centre, Region(1000, 750, 3000, 2250), 4f / 3)
        assertEquals(Region(1895, 1395, 2105, 1605), zoomed)
    }

    @Test
    fun exposure_steps_round_to_the_camera_and_stay_in_range() {
        val m = MeteringState(evStep = 1f / 6, evMin = -12, evMax = 12)
        assertEquals(4, m.stepsFor(0.7f))
        assertEquals(12, m.stepsFor(5f))
        assertEquals(-12, m.stepsFor(-5f))
        assertEquals(0, MeteringState().stepsFor(1f))
        assertEquals(0.6667f, m.copy(evSteps = 4).ev, 1e-4f)
    }
}
