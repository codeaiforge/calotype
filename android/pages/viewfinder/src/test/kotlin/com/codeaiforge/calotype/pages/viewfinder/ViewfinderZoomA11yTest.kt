// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.viewfinder

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import com.codeaiforge.calotype.features.switchlens.api.Zoom
import com.codeaiforge.calotype.features.switchlens.api.ZoomLens
import com.codeaiforge.calotype.pages.viewfinder.ui.PREVIEW_ASPECT
import com.codeaiforge.calotype.pages.viewfinder.ui.ViewfinderZoom
import com.codeaiforge.calotype.pages.viewfinder.ui.ZoomControls
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme
import com.codeaiforge.calotype.shared.ui.theme.MinTouchTarget
import com.codeaiforge.calotype.widgets.lensswitcher.api.LensOption
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Zoom (#71, Figma screen 31): the ruler is an adjustable "Zoom" for TalkBack whose value is
 * announced, the lens switcher shows the same value, lens taps and ruler changes switch the
 * camera both ways, and past 2× the crop is named honestly.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xxhdpi")
class ViewfinderZoomA11yTest {
    @get:Rule val compose = createComposeRule()

    private val options = listOf(LensOption("2", 0.66f, 16), LensOption("0", 1f, 24))
    private val lenses = options.map { ZoomLens(it.key, it.zoom) }
    private var selected by mutableStateOf("0")
    private var crop by mutableFloatStateOf(1f)

    /** What the Zoomer does to the camera, without one. */
    private fun zoomTo(value: Float) {
        val stop = Zoom.stop(value, lenses)!!
        selected = stop.lens.id
        crop = stop.crop
    }

    @Composable
    private fun Preview(zooming: Boolean, talkBack: Boolean) {
        val base = lenses.first { it.id == selected }.base
        Box(Modifier.fillMaxWidth().aspectRatio(PREVIEW_ASPECT).background(CalotypeColor.Surface6)) {
            ZoomControls(ViewfinderZoom(base * crop, crop, FRAME_PIXELS, zooming, talkBack), options, selected) { v, _ -> zoomTo(v) }
        }
    }

    @Test
    fun the_ruler_is_adjustable_announces_its_value_and_agrees_with_the_lens_switcher() {
        compose.setContent { CalotypeTheme { Preview(zooming = false, talkBack = true) } }
        val ruler = compose.onNodeWithContentDescription("Zoom")
        ruler
            .assertHeightIsAtLeast(MinTouchTarget)
            .assert(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "1×, whole frame"))

        ruler.performSemanticsAction(SemanticsActions.SetProgress) { it(2.5f) }
        assertEquals(2.5f, crop)
        ruler.assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "2.5×, 1.9 megapixel crop, past 2×: less real detail")
        )
        // The lens buttons keep their labels while zoomed, so 1× is always there to go back.
        compose.onNodeWithText("1×").assertIsDisplayed()
        compose.onNodeWithText("24mm").assertIsDisplayed()
        compose.onNodeWithText("2.5× · past 2×: a 1.9 MP crop, less real detail").assertIsDisplayed()

        // Lens to zoom: the ultra-wide is 0.6×, and the note goes.
        compose.onNodeWithContentDescription("Ultra-wide, 16 millimetre").performClick().assertIsSelected()
        assertEquals("2" to 1f, selected to crop)
        ruler.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "0.6×, ultra-wide camera"))
        compose.onNodeWithText("2.5× · past 2×: a 1.9 MP crop, less real detail").assertDoesNotExist()

        // Zoom to lens: the ruler back to 1× selects the main camera again.
        ruler.performSemanticsAction(SemanticsActions.SetProgress) { it(1f) }
        assertEquals("0" to 1f, selected to crop)
        compose.onNodeWithContentDescription("Main, 24 millimetre").assertIsSelected()
    }

    /** Figma screen 31: at 2.6× the ruler sits above the lens buttons, the note on top. */
    @Test
    fun zoomed_past_2x_matches_figma_screen_31() {
        zoomTo(2.6f)
        compose.setContent { CalotypeTheme { Preview(zooming = true, talkBack = false) } }
        compose.onNodeWithContentDescription("Zoom").assertIsDisplayed()
        compose.onNodeWithText("2.6× · past 2×: a 1.8 MP crop, less real detail").assertIsDisplayed()
        compose.onNodeWithContentDescription("Main, 24 millimetre").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/viewfinder-zoom.png")
    }

    /** After the pinch ends the photo is still cropped: the ruler stays, and 1× takes it back. */
    @Test
    fun one_tap_on_1x_leaves_the_zoom() {
        zoomTo(2.5f)
        compose.setContent { CalotypeTheme { Preview(zooming = false, talkBack = false) } }
        compose.onNodeWithContentDescription("Zoom").assertIsDisplayed()
        compose.onNodeWithContentDescription("Main, 24 millimetre").performClick()
        assertEquals("0" to 1f, selected to crop)
    }

    private companion object {
        /** The Redmi's main RAW frame, 4000 × 3000. */
        const val FRAME_PIXELS = 12_000_000L
    }
}
