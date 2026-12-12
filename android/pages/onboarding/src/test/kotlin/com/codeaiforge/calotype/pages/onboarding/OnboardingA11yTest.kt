// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.onboarding

import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.codeaiforge.calotype.pages.onboarding.ui.CameraBusyScreen
import com.codeaiforge.calotype.pages.onboarding.ui.CameraOffScreen
import com.codeaiforge.calotype.pages.onboarding.ui.FirstLaunchScreen
import com.codeaiforge.calotype.pages.onboarding.ui.NoRawScreen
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

/** fsd-guide rule 7: TalkBack labels and 48 dp touch targets on the onboarding screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xxhdpi")
class OnboardingA11yTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun first_launch_asks_for_the_camera() {
        var asked = false
        var privacy = false
        compose.setContent { CalotypeTheme { FirstLaunchScreen(onAllowCamera = { asked = true }, onPrivacy = { privacy = true }) } }
        compose.onNodeWithText("A camera that tells you what it did.").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/first-launch.png")
        compose.onNodeWithText("Allow camera").assertHeightIsAtLeast(MinTouchTarget).performClick()
        compose.onNodeWithText("Privacy").assertHeightIsAtLeast(MinTouchTarget).performClick()
        assertTrue(asked && privacy)
    }

    @Test
    fun camera_off_offers_settings_and_photos() {
        var settings = false
        var photos = false
        compose.setContent { CalotypeTheme { CameraOffScreen(onOpenSettings = { settings = true }, onViewPhotos = { photos = true }) } }
        compose.onNodeWithText("Camera access is off").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/camera-off.png")
        compose.onNodeWithText("Open phone settings").assertHeightIsAtLeast(MinTouchTarget).performClick()
        compose.onNodeWithText("View my photos").assertHeightIsAtLeast(MinTouchTarget).performClick()
        assertTrue(settings && photos)
    }

    @Test
    fun camera_busy_offers_try_again_and_photos() {
        var retried = false
        var photos = false
        compose.setContent { CalotypeTheme { CameraBusyScreen(onTryAgain = { retried = true }, onViewPhotos = { photos = true }) } }
        compose.onNode(isHeading() and hasText("The camera is busy")).assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/camera-busy.png")
        compose.onNodeWithText("Try again").assertHasClickAction().assertHeightIsAtLeast(MinTouchTarget).performClick()
        compose.onNodeWithText("View my photos").assertHasClickAction().assertHeightIsAtLeast(MinTouchTarget).performClick()
        assertTrue(retried && photos)
    }

    @Test
    fun no_raw_explains_and_continues() {
        var continued = false
        compose.setContent { CalotypeTheme { NoRawScreen(onContinue = { continued = true }) } }
        compose.onNode(isHeading() and hasText("No RAW on this phone")).assertIsDisplayed()
        compose.onNodeWithText("new photos do not", substring = true).assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/no-raw.png")
        compose.onNodeWithText("Continue").assertHasClickAction().assertHeightIsAtLeast(MinTouchTarget).performClick()
        assertTrue(continued)
    }

    @Test
    fun first_launch_without_raw_does_not_promise_merging() {
        compose.setContent { CalotypeTheme { FirstLaunchScreen(onAllowCamera = {}, onPrivacy = {}, rawMerging = false) } }
        compose.onNodeWithText("Many frames, one clean photo").assertDoesNotExist()
        compose.onNodeWithText("Nothing invented").assertIsDisplayed()
    }
}
