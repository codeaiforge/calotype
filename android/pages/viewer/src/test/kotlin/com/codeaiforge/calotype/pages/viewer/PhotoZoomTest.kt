// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.viewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import com.codeaiforge.calotype.pages.viewer.ui.ZoomState
import org.junit.Assert.assertEquals
import org.junit.Test

/** A taken photo zooms where the fingers are, not around the screen's centre. */
class PhotoZoomTest {
    // Offset compares float bits, so -0 is not 0: compare the coordinates.
    private fun assertNear(expected: Offset, actual: Offset) {
        assertEquals(expected.x, actual.x, 0.001f)
        assertEquals(expected.y, actual.y, 0.001f)
    }

    // A 4000 × 3000 photo fitted to a 1000 × 2000 view: 0.25 screen px per photo px, 100 % at 4×.
    private fun state() = ZoomState(actual = 4f, size = IntSize(4000, 3000), fit = 0.25f, view = IntSize(1000, 2000))

    @Test
    fun a_pinch_keeps_the_point_between_the_fingers_still() {
        val z = state()
        // Fingers 300 px right of the centre: that point of the photo stays under them.
        z.pinch(change = 2f, pan = Offset.Zero, centroid = Offset(800f, 1000f))
        assertEquals(2f, z.zoom, 0f)
        assertNear(Offset(-300f, 0f), z.offset)
    }

    @Test
    fun a_double_tap_zooms_in_on_the_spot_tapped() {
        val z = state()
        val (zoom, offset) = z.toggleTarget(at = Offset(600f, 1000f))
        assertEquals(4f, zoom, 0f)
        // 100 px right of the centre, ×4: the spot stays put (-300), within the pan limit (±1500).
        assertNear(Offset(-300f, 0f), offset)
    }

    @Test
    fun a_double_tap_when_zoomed_fits_again() {
        val z = state()
        z.pinch(change = 2f, pan = Offset.Zero, centroid = Offset(800f, 1000f))
        assertEquals(1f to Offset.Zero, z.toggleTarget(at = Offset(100f, 100f)))
    }
}
