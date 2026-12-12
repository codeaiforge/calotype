// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.onboarding

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.codeaiforge.calotype.pages.onboarding.api.CameraBusyPage
import com.codeaiforge.calotype.pages.onboarding.api.NoRawPage
import com.codeaiforge.calotype.pages.onboarding.api.lacksRaw
import com.codeaiforge.calotype.pages.onboarding.ui.FirstLaunchScreen
import com.codeaiforge.calotype.shared.camera.CameraFacts
import com.codeaiforge.calotype.shared.camera.CameraState
import com.codeaiforge.calotype.shared.config.readFlag
import com.codeaiforge.calotype.shared.config.writeFlag
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Screen 38 decides from the camera list, once; screen 36 leaves when the camera stops being in use. */
@RunWith(RobolectricTestRunner::class)
class OnboardingPagesTest {
    @get:Rule val compose = createComposeRule()

    private fun camera(facing: String, raw: Boolean) =
        CameraFacts("$facing-$raw", facing, "FULL", raw, raw, yuvReprocessing = false, logical = false, ois = false, equivalentMm = null)

    /** NoRawPage on a phone with one back camera, with or without RAW. */
    private fun showNoRawPage(backRaw: Boolean, onContinue: () -> Unit) {
        val cameras = listOf(camera("back", backRaw))
        compose.setContent { CalotypeTheme { NoRawPage(onContinue, cameras = { cameras }) } }
    }

    @Test
    fun lacks_raw_only_when_no_back_camera_has_it() {
        assertFalse("an empty list is not proof", lacksRaw(emptyList()))
        assertTrue("front-only RAW", lacksRaw(listOf(camera("back", raw = false), camera("front", raw = true))))
        assertFalse(lacksRaw(listOf(camera("back", raw = false), camera("back", raw = true))))
    }

    @Test
    fun no_raw_seen_already_goes_straight_on() {
        writeFlag(RuntimeEnvironment.getApplication(), "no_raw_seen", true)
        var continued = false
        showNoRawPage(backRaw = false) { continued = true }
        compose.waitUntil { continued }
        compose.onNodeWithText("No RAW on this phone").assertDoesNotExist()
    }

    @Test
    fun no_raw_shows_once_and_remembers() {
        val context = RuntimeEnvironment.getApplication()
        var continued = false
        showNoRawPage(backRaw = false) { continued = true }
        compose.waitUntil { compose.onAllNodesWithText("No RAW on this phone").fetchSemanticsNodes().isNotEmpty() }
        assertFalse(continued)
        compose.onNodeWithText("Continue").performClick()
        assertTrue(continued && readFlag(context, "no_raw_seen", false))
    }

    @Test
    fun raw_phone_goes_straight_on() {
        var continued = false
        showNoRawPage(backRaw = true) { continued = true }
        compose.waitUntil { continued }
    }

    @Test
    fun first_launch_promises_nothing_until_the_cameras_are_known() {
        compose.setContent { CalotypeTheme { FirstLaunchScreen(onAllowCamera = {}, onPrivacy = {}, rawMerging = null) } }
        compose.onNodeWithText("Many frames, one clean photo").assertDoesNotExist()
        compose.onNodeWithText("Nothing invented").assertDoesNotExist()
        compose.onNodeWithText("Allow camera").assertExists()
    }

    @Test
    fun busy_page_waits_while_in_use_and_goes_back_when_it_ends() {
        val state = MutableStateFlow<CameraState>(CameraState.InUse)
        var retried = 0
        var tries = 0
        compose.setContent {
            CalotypeTheme { CameraBusyPage(state, onTryAgain = { tries++ }, onRetry = { retried++ }, onViewPhotos = {}) }
        }
        compose.onNodeWithText("Try again").performClick()
        compose.waitForIdle()
        assertEquals(1, tries)
        assertEquals("still in use: stays", 0, retried)
        state.value = CameraState.Closed
        compose.waitUntil { retried == 1 }
    }
}
