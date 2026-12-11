// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.viewfinder

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.entities.overlaysettings.api.OverlaySettings
import com.codeaiforge.calotype.features.switchlens.api.CameraFlip
import com.codeaiforge.calotype.pages.viewfinder.ui.ViewfinderScreen
import com.codeaiforge.calotype.shared.camera.Facing
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme
import com.codeaiforge.calotype.shared.ui.theme.MinTouchTarget
import com.codeaiforge.calotype.widgets.lensswitcher.api.LensOption
import com.codeaiforge.calotype.widgets.lensswitcher.api.LensSwitcher
import com.codeaiforge.calotype.widgets.shutterbar.api.ShutterBar
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** fsd-guide rule 7: TalkBack labels and 48 dp touch targets on the viewfinder page. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xxhdpi")
class ViewfinderA11yTest {
    @get:Rule val compose = createComposeRule()

    private fun fakePreview(): @androidx.compose.runtime.Composable BoxScope.() -> Unit = {
        Box(Modifier.fillMaxSize().background(CalotypeColor.Surface6).semantics { contentDescription = "Camera preview" })
    }

    @Test
    fun overlay_toggles_are_labelled_large_and_report_state() {
        var settings = OverlaySettings()
        compose.setContent {
            CalotypeTheme { ViewfinderScreen(settings, { settings = it }, message = null, action = null, preview = fakePreview()) }
        }
        for (label in listOf("Grid", "Level", "Zebra", "Peaking")) {
            compose.onNodeWithText(label).assertWidthIsAtLeast(MinTouchTarget).assertHeightIsAtLeast(MinTouchTarget)
        }
        compose.onNodeWithText("Grid").assertIsOn()
        compose.onNodeWithText("Zebra").performClick()
        assertTrue(settings.zebra)
        compose.onNodeWithContentDescription("Camera preview").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/viewfinder.png")
    }

    @Test
    fun a_photo_being_processed_is_announced_and_stays_large() {
        compose.setContent {
            CalotypeTheme {
                ShutterBar(
                    enabled = true,
                    status = "Keep shooting. Photos finish in the background.",
                    onShutter = {},
                    onOpenPhotos = {},
                    processing = 0.6f,
                    pending = 2
                )
            }
        }
        compose
            .onNodeWithContentDescription("Open photos")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Processing 2 photos"))
            .assertWidthIsAtLeast(MinTouchTarget)
            .assertHeightIsAtLeast(MinTouchTarget)
        compose.onNodeWithText("Keep shooting. Photos finish in the background.").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/viewfinder-processing.png")
    }

    @Test
    fun camera_access_off_offers_a_large_labelled_button() {
        var asked = false
        compose.setContent {
            CalotypeTheme {
                ViewfinderScreen(
                    OverlaySettings(),
                    {},
                    message = "Calotype needs the camera to show the viewfinder.",
                    action = "Allow camera" to { asked = true },
                    preview = {}
                )
            }
        }
        compose.onNodeWithText("Calotype needs the camera to show the viewfinder.").assertIsDisplayed()
        compose.onNodeWithText("Allow camera").assertHeightIsAtLeast(MinTouchTarget).performClick()
        assertTrue(asked)
    }

    /** Camera flip (Figma node 21:147): labelled by what it does next, 52 dp, amber when front. */
    @Test
    fun camera_flip_is_labelled_large_and_switches() {
        var facing by mutableStateOf(Facing.Back)
        compose.setContent {
            CalotypeTheme {
                Box(Modifier.background(CalotypeColor.BgCanvas)) {
                    ShutterBar(
                        enabled = true,
                        status = "Your photo is saved as others see you (not mirrored)",
                        onShutter = {},
                        trailing = { CameraFlip(facing, onSwitch = { facing = if (facing == Facing.Back) Facing.Front else Facing.Back }) }
                    )
                }
            }
        }
        compose.onNodeWithContentDescription("Switch to front camera")
            .assertWidthIsAtLeast(MinTouchTarget)
            .assertHeightIsAtLeast(MinTouchTarget)
            .performClick()
        compose.onNodeWithContentDescription("Switch to back camera").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(300)
        compose.onRoot().captureRoboImage("src/test/screenshots/shutter-bar-front.png")
    }

    /** Lens switcher (Figma component 2:80): labelled lenses, 48 dp, selection announced. */
    @Test
    fun lens_switcher_is_labelled_large_and_reports_the_selected_lens() {
        val options = listOf(LensOption("2", 0.6f, 16), LensOption("0", 1f, 24))
        var selected by mutableStateOf("0")
        compose.setContent {
            CalotypeTheme {
                Box(Modifier.background(CalotypeColor.Surface6).padding(16.dp)) {
                    LensSwitcher(options, selected, onSelect = { selected = it.key })
                }
            }
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/lens-switcher.png")
        compose.onNodeWithContentDescription("Main, 24 millimetre").assertIsSelected()
        compose.onNodeWithContentDescription("Ultra-wide, 16 millimetre")
            .assertWidthIsAtLeast(MinTouchTarget)
            .assertHeightIsAtLeast(MinTouchTarget)
            .assertIsNotSelected()
            .performClick()
        compose.onNodeWithContentDescription("Ultra-wide, 16 millimetre").assertIsSelected()
        assertEquals("2", selected)
    }
}
