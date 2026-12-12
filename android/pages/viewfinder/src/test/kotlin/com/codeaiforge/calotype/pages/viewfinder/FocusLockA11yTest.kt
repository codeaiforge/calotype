// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.viewfinder

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.codeaiforge.calotype.entities.overlaysettings.api.OverlaySettings
import com.codeaiforge.calotype.features.manualexposure.api.FOCUS_HINT
import com.codeaiforge.calotype.features.manualexposure.api.FocusExposureOverlay
import com.codeaiforge.calotype.pages.viewfinder.ui.ViewfinderScreen
import com.codeaiforge.calotype.shared.camera.MeteringState
import com.codeaiforge.calotype.shared.camera.PreviewPoint
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme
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

/** Screen 30 (Figma node 38:128): every focus and exposure action is reachable without gestures. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xxhdpi")
class FocusLockA11yTest {
    @get:Rule val compose = createComposeRule()

    /** Figma: focus box centred at (197, 253) dp of the 390 × 500 dp preview, locked at +0.7 EV. */
    private val figma =
        MeteringState(
            point = PreviewPoint(197f / 390, 253f / 500),
            locked = true,
            evSteps = 4,
            evStep = 1f / 6,
            evMin = -24,
            evMax = 24,
            canFocus = true
        )

    /** Runs a TalkBack custom action on the overlay, as TalkBack's actions menu does. */
    private fun customAction(label: String) {
        compose.waitForIdle()
        val action =
            compose
                .onNodeWithContentDescription("Focus and exposure")
                .fetchSemanticsNode()
                .config[SemanticsActions.CustomActions]
                .first { it.label == label }
        compose.runOnUiThread { action.action() }
        compose.waitForIdle()
    }

    @Test
    fun focus_lock_and_exposure_have_talkback_actions() {
        var state by mutableStateOf(figma)
        val focused = mutableListOf<Pair<PreviewPoint, Boolean>>()
        compose.setContent {
            CalotypeTheme {
                ViewfinderScreen(
                    OverlaySettings(),
                    {},
                    message = null,
                    action = null,
                    bottom = { ShutterBar(enabled = true, status = FOCUS_HINT, onShutter = {}, onOpenPhotos = {}) }
                ) {
                    Box(Modifier.fillMaxSize().background(CalotypeColor.Surface6))
                    FocusExposureOverlay(
                        state = state,
                        onFocus = { p, lock ->
                            focused += p to lock
                            state = state.copy(point = p, locked = lock)
                        },
                        onLock = { state = state.copy(locked = it) },
                        onExposureSteps = { state = state.copy(evSteps = it.coerceIn(state.evMin, state.evMax)) }
                    )
                }
            }
        }
        compose.onNodeWithText("AE/AF LOCK", useUnmergedTree = true).assertExists()
        compose.onNodeWithText(FOCUS_HINT).assertExists()
        compose.onRoot().captureRoboImage("src/test/screenshots/viewfinder-focus-lock.png")
        compose
            .onNodeWithContentDescription("Focus and exposure")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Focused where tapped, locked, exposure +0.7"))

        customAction("Brighter")
        assertEquals(6, state.evSteps)
        customAction("Darker")
        customAction("Darker")
        assertEquals(2, state.evSteps)
        customAction("Unlock focus and exposure")
        compose.waitForIdle()
        assertTrue(!state.locked)
        compose.onNodeWithText("AE/AF LOCK", useUnmergedTree = true).assertDoesNotExist()
        customAction("Lock focus and exposure")
        assertTrue(state.locked)
        customAction("Focus on the centre")
        assertEquals(PreviewPoint.Centre to false, focused.last())
    }

    @Test
    fun tap_focuses_and_hold_locks_where_touched() {
        var state by mutableStateOf(MeteringState(evStep = 1f / 6, evMin = -24, evMax = 24, canFocus = true))
        compose.setContent {
            CalotypeTheme {
                Box(Modifier.fillMaxSize()) {
                    FocusExposureOverlay(
                        state = state,
                        onFocus = { p, lock -> state = state.copy(point = p, locked = lock) },
                        onLock = { state = state.copy(locked = it) },
                        onExposureSteps = {}
                    )
                }
            }
        }
        val overlay = compose.onNodeWithContentDescription("Focus and exposure")
        overlay.performClick()
        assertEquals(0.5f, state.point!!.x, 0.01f)
        assertTrue(!state.locked)
        overlay.performTouchInput { longClick(centerLeft.copy(x = width * 0.25f)) }
        compose.waitForIdle()
        assertEquals(0.25f, state.point!!.x, 0.01f)
        assertTrue(state.locked)
    }
}
