// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.viewfinder

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.codeaiforge.calotype.entities.overlaysettings.api.OverlaySettings
import com.codeaiforge.calotype.pages.viewfinder.ui.ViewfinderScreen
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme
import com.codeaiforge.calotype.shared.ui.theme.MinTouchTarget
import com.github.takahirom.roborazzi.captureRoboImage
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

    private fun fakePreview() =
        @androidx.compose.runtime.Composable {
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
}
