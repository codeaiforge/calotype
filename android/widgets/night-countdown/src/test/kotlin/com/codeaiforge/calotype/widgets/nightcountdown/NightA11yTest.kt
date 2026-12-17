// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.widgets.nightcountdown

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.features.capturephoto.api.NightState
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme
import com.codeaiforge.calotype.shared.ui.theme.MinTouchTarget
import com.codeaiforge.calotype.widgets.nightcountdown.api.NightCountdown
import com.codeaiforge.calotype.widgets.nightcountdown.api.RING_TAG
import com.codeaiforge.calotype.widgets.nightcountdown.api.ringFill
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import uniffi.calotype_ffi.BurstExposurePlan

/** #76, Figma screen 3 (node 4:149): Night's countdown, its copy, Stop, and what TalkBack hears. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NightA11yTest {
    @get:Rule val compose = createComposeRule()

    private val tripod =
        BurstExposurePlan(
            afterPress = true,
            exposureNs = 1_333_333_333u,
            iso = 135u,
            frames = 12u,
            aeExposureNs = 66_000_000u,
            aeIso = 6000u,
            motionDegS = 0.05f,
            oisOn = true,
            predictedBlurPx = 0.4f,
            predictedNoiseRatio = 0.1f,
            rule = "night, tripod: 12 frames in the 16 s budget",
            tripod = true,
            stoppedAfter = null
        )

    private val announced = SemanticsMatcher("a live region") { it.config.getOrNull(SemanticsProperties.LiveRegion) != null }

    private fun liveText(): String = compose.onNode(announced, useUnmergedTree = true).fetchSemanticsNode()
        .config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().joinToString()

    @Test
    fun idle_on_a_tripod_shows_the_plan() {
        compose.setContent { CalotypeTheme { NightCountdown(NightState.Idle(tripod), onStop = {}) } }
        compose.onNodeWithText("On a surface · 16 s").assertIsDisplayed()
        compose.onNodeWithText("Exposure").assertIsDisplayed()
        compose.onNodeWithText("1.3 s").assertIsDisplayed()
        compose.onNodeWithText("ISO").assertIsDisplayed()
        compose.onNodeWithText("135").assertIsDisplayed()
        compose.onNodeWithText("Frames").assertIsDisplayed()
        compose.onNodeWithText("Holding the phone by hand? Night takes shorter frames and combines them.").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/night-idle-tripod.png")
    }

    @Test
    fun exposing_counts_up_and_stop_is_a_labelled_button() {
        var stopped = false
        compose.setContent { CalotypeTheme { NightCountdown(NightState.Exposing(12_000, 16_000, 9, tripod), onStop = { stopped = true }) } }
        compose.onNodeWithText("12 s").assertDoesNotExist()
        compose.onRoot().captureRoboImage("src/test/screenshots/night-exposing.png")
        compose.onNodeWithText("Stop exposure").assertHeightIsAtLeast(MinTouchTarget).performClick()
        assertTrue(stopped)
    }

    @Test
    fun settling_says_so() {
        compose.setContent { CalotypeTheme { NightCountdown(NightState.Settling, onStop = {}) } }
        compose.onNodeWithText("Settling…", useUnmergedTree = true).assertIsDisplayed()
        assertEquals("Night photo, settling, keep still", liveText())
        compose.onRoot().captureRoboImage("src/test/screenshots/night-settling.png")
    }

    @Test
    fun the_start_is_announced_once_not_every_second() {
        var state: NightState by mutableStateOf(NightState.Exposing(0, 16_000, 0, tripod))
        compose.setContent { CalotypeTheme { NightCountdown(state, onStop = {}) } }
        assertEquals("Night photo, 16 seconds, keep still", liveText())
        state = NightState.Exposing(1_000, 16_000, 0, tripod)
        compose.waitForIdle()
        assertEquals("Night photo, 16 seconds, keep still", liveText())
        // The seconds themselves are kept from TalkBack: nothing to read out each tick.
        compose.onNodeWithText("1 s").assertDoesNotExist()
    }

    @Test
    fun nothing_is_announced_while_idle() {
        compose.setContent { CalotypeTheme { NightCountdown(NightState.Idle(tripod), onStop = {}) } }
        compose.onNode(announced, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun the_announcement_is_the_pill_not_a_hidden_node() {
        compose.setContent { CalotypeTheme { NightCountdown(NightState.Exposing(0, 16_000, 0, tripod), onStop = {}) } }
        val node = compose.onNode(announced, useUnmergedTree = true).fetchSemanticsNode()
        assertTrue("a visible pill, not a 1 dp node: ${node.size}", node.size.width > 10 && node.size.height > 10)
    }

    @Test
    fun handheld_says_so_with_its_length() {
        val hand = tripod.copy(exposureNs = 333_333_333u, tripod = false, rule = "night, handheld")
        compose.setContent { CalotypeTheme { NightCountdown(NightState.Idle(hand), onStop = {}) } }
        compose.onNodeWithText("Handheld · 4 s").assertIsDisplayed()
    }

    @Test
    fun the_ring_clears_the_chips_in_a_4_3_preview() {
        // The phone's preview (390 dp × 4:3) with the lens switcher's space under it (ModeOverlay).
        compose.setContent {
            CalotypeTheme {
                Box(Modifier.size(390.dp, 520.dp)) {
                    NightCountdown(NightState.Exposing(12_000, 16_000, 9, tripod), onStop = {}, Modifier.padding(bottom = 64.dp))
                }
            }
        }
        val ring = compose.onNodeWithTag(RING_TAG, useUnmergedTree = true).getBoundsInRoot()
        val chip = compose.onNodeWithText("Exposure", useUnmergedTree = true).getBoundsInRoot()
        val pill = compose.onNodeWithText("On a surface · 16 s", useUnmergedTree = true).getBoundsInRoot()
        assertTrue("ring ${ring.bottom} over the chips ${chip.top}", ring.bottom <= chip.top)
        assertTrue("ring ${ring.top} under the pill ${pill.bottom}", ring.top >= pill.bottom)
        compose.onRoot().captureRoboImage("src/test/screenshots/night-exposing-4-3.png")
    }

    @Test
    fun the_ring_shows_the_elapsed_share_without_easing() {
        // No animation at all: with animations off (or on) the ring jumps to each tick.
        assertEquals(0.75f, ringFill(NightState.Exposing(12_000, 16_000, 9, tripod)), 0f)
        assertEquals(0f, ringFill(NightState.Settling), 0f)
    }
}
