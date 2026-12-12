// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.viewfinder

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.codeaiforge.calotype.entities.overlaysettings.api.OverlaySettings
import com.codeaiforge.calotype.pages.viewfinder.ui.CANCEL_CAPTION
import com.codeaiforge.calotype.pages.viewfinder.ui.SelfTimerOverlay
import com.codeaiforge.calotype.pages.viewfinder.ui.ViewfinderScreen
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme
import com.codeaiforge.calotype.shared.ui.theme.MinTouchTarget
import com.codeaiforge.calotype.widgets.shutterbar.api.ShutterBar
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Self-timer countdown (Figma screen 32, #72): spoken by TalkBack, shown large, cancelled by the shutter. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xxhdpi")
class SelfTimerA11yTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun the_countdown_is_large_spoken_and_the_shutter_cancels_it() {
        var remaining by mutableStateOf<Int?>(3)
        compose.setContent {
            CalotypeTheme {
                ViewfinderScreen(
                    OverlaySettings(),
                    {},
                    message = null,
                    action = null,
                    bottom = {
                        ShutterBar(
                            enabled = true,
                            status = CANCEL_CAPTION.takeIf { remaining != null },
                            onShutter = { remaining = null }
                        )
                    }
                ) {
                    Box(Modifier.fillMaxSize().background(CalotypeColor.Surface6))
                    SelfTimerOverlay("3 s", remaining)
                }
            }
        }
        compose.onNodeWithText("Self-timer 3 s").assertIsDisplayed()
        compose
            .onNodeWithContentDescription("3")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Assertive))
            .assertWidthIsAtLeast(MinTouchTarget)
            .assertHeightIsAtLeast(MinTouchTarget)
        compose.onNodeWithText(CANCEL_CAPTION).assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/viewfinder-self-timer.png")

        remaining = 2
        compose.onNodeWithContentDescription("2").assertIsDisplayed()
        compose.onNodeWithContentDescription("Take photo").performClick()
        assertNull(remaining)
        compose.onNodeWithText(CANCEL_CAPTION).assertDoesNotExist()
    }
}
