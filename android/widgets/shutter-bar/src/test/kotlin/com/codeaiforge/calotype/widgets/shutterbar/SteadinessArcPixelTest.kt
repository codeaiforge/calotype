// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.widgets.shutterbar

import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme
import com.codeaiforge.calotype.widgets.shutterbar.api.ShutterBar
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** #102: the amber arc is drawn over the ring's grey border, not under it (the phone showed a grey ring at fill 1). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xxhdpi")
class SteadinessArcPixelTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun aFullArcShowsAmberOnTheRing() {
        compose.setContent { CalotypeTheme { ShutterBar(enabled = true, status = null, onShutter = {}, steadiness = 1f) } }
        val image = compose.onNodeWithContentDescription("Take photo").captureToImage().asAndroidBitmap()
        // The top of the ring, in the middle of its 4 dp stroke (xxhdpi: 3 px per dp).
        val top = image.getPixel(image.width / 2, 6)
        assertEquals(CalotypeColor.AccentDefault.toArgb(), top)
    }
}
