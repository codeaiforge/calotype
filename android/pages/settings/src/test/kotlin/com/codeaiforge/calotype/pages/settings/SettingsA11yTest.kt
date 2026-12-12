// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.codeaiforge.calotype.pages.settings.ui.KeepRawFrames
import com.codeaiforge.calotype.pages.settings.ui.LocationRow
import com.codeaiforge.calotype.pages.settings.ui.SettingsScreen
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme
import com.codeaiforge.calotype.shared.ui.theme.MinTouchTarget
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** fsd-guide rule 7: TalkBack labels and 48 dp touch targets on the Settings page. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xxhdpi")
class SettingsA11yTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun switches_are_labelled_large_and_report_state() {
        compose.setContent {
            CalotypeTheme {
                var show by remember { mutableStateOf(true) }
                SettingsScreen(show, { show = it }, onBack = {})
            }
        }
        val record = compose.onNodeWithContentDescription("Show what was done to each photo")
        record.assertHeightIsAtLeast(MinTouchTarget).assertIsOn()
        compose.onRoot().captureRoboImage("src/test/screenshots/settings.png")
        record.performClick().assertIsOff()
        compose.onNodeWithContentDescription("Back").assertHeightIsAtLeast(MinTouchTarget)
    }

    @Test
    fun keep_raw_frames_shows_the_period_and_opens_storage() {
        var opened = false
        compose.setContent {
            CalotypeTheme { SettingsScreen(true, {}, onBack = {}, keepRawFrames = KeepRawFrames("30 days") { opened = true }) }
        }
        compose.onNodeWithText("30 days").assertIsDisplayed()
        compose.onNodeWithText("Keep raw frames for re-developing").assertHasClickAction().performClick()
        assertTrue(opened)
    }

    @Test
    fun location_in_photos_shows_its_state_and_opens_the_explanation() {
        var on by mutableStateOf(false)
        var opened = 0
        compose.setContent { CalotypeTheme { SettingsScreen(true, {}, onBack = {}, location = LocationRow(on) { opened++ }) } }
        compose.onNodeWithText("Location in photos").assertHasClickAction().assertHeightIsAtLeast(MinTouchTarget)
        compose.onNodeWithText("Off").assertIsDisplayed()
        compose.onNodeWithText("Location in photos").performClick()
        on = true
        compose.onNodeWithText("On").assertIsDisplayed()
        assertEquals(1, opened)
    }

    @Test
    fun help_opens_how_calotype_works() {
        var opened = false
        compose.setContent { CalotypeTheme { SettingsScreen(true, {}, onBack = {}, onHelp = { opened = true }) } }
        compose.onNodeWithText("How Calotype works").performScrollTo().assertHasClickAction()
            .assertHeightIsAtLeast(MinTouchTarget).performClick()
        assertTrue(opened)
    }

    @Test
    fun hardware_row_only_in_debug_builds() {
        var debug by mutableStateOf(false)
        var opened = false
        compose.setContent {
            CalotypeTheme { SettingsScreen(true, {}, onBack = {}, onHardware = if (debug) ({ opened = true }) else null) }
        }
        compose.onNodeWithText("Hardware").assertDoesNotExist()
        debug = true
        compose.onNodeWithText("Hardware").performScrollTo().assertHasClickAction().assertHeightIsAtLeast(MinTouchTarget).performClick()
        assertTrue(opened)
    }
}
