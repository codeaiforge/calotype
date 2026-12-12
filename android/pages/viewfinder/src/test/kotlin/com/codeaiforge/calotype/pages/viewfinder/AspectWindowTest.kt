// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.viewfinder

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import com.codeaiforge.calotype.entities.camerasession.api.PhotoAspect
import com.codeaiforge.calotype.pages.viewfinder.ui.aspectWindow
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The preview frames what the develop's aspect_crop keeps (#73). */
@RunWith(RobolectricTestRunner::class)
class AspectWindowTest {
    /** Figma's 390 × 500 dp preview with the 3:4 upright camera picture, fitted. */
    private val box = Size(390f, 500f)
    private val camera = 3f / 4f

    private fun assertRect(expected: Rect, actual: Rect) {
        listOf(expected.left to actual.left, expected.top to actual.top, expected.right to actual.right, expected.bottom to actual.bottom)
            .forEach { (e, a) -> assertEquals(e, a, 0.01f) }
    }

    @Test
    fun each_shape_is_centred_inside_the_fitted_picture() {
        assertRect(Rect(7.5f, 0f, 382.5f, 500f), aspectWindow(box, camera, PhotoAspect.Classic.portraitRatio))
        // 9:16 of a 375 × 500 picture: full height, 281.25 wide.
        assertRect(Rect(54.375f, 0f, 335.625f, 500f), aspectWindow(box, camera, PhotoAspect.Wide.portraitRatio))
        // 1:1: full width of the picture, 375 tall.
        assertRect(Rect(7.5f, 62.5f, 382.5f, 437.5f), aspectWindow(box, camera, PhotoAspect.Square.portraitRatio))
    }

    @Test
    fun records_name_their_shape() {
        val record = """{"steps":[{"name":"orient","params":{}},{"name":"aspect_crop","params":{"aspect":"16:9"}}]}"""
        assertEquals(PhotoAspect.Wide, PhotoAspect.ofRecord(record))
        assertEquals(null, PhotoAspect.ofRecord("""{"steps":[]}"""))
        assertEquals(null, PhotoAspect.ofRecord("not json"))
    }
}
