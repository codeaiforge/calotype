// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.calibration

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.codeaiforge.calotype.pages.calibration.ui.CalibrationScreen
import com.codeaiforge.calotype.pages.calibration.ui.Corner
import com.codeaiforge.calotype.pages.calibration.ui.Step
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme
import com.codeaiforge.calotype.shared.ui.theme.MinTouchTarget
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** fsd-guide rule 7: TalkBack labels and 48 dp touch targets on the calibration page (screens 13, 22). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xxhdpi")
class CalibrationA11yTest {
    @get:Rule val compose = createComposeRule()

    private fun show(step: Step, onReady: () -> Unit = {}, onPrint: () -> Unit = {}, onUse: () -> Unit = {}) = compose.setContent {
        CalotypeTheme {
            CalibrationScreen(step, onCancel = {
            }, onReady = onReady, onShowOnScreen = {}, onPrint = onPrint, onUse = onUse, onTryAgain = {})
        }
    }

    @Test
    fun step_one_offers_both_ways_to_show_the_board() {
        var ready = 0
        var printed = 0
        show(Step.Ready, onReady = { ready++ }, onPrint = { printed++ })
        compose.onRoot().captureRoboImage("src/test/screenshots/calibration-1.png")
        compose.onNodeWithText("Show on a screen").assertHeightIsAtLeast(MinTouchTarget)
        compose.onNodeWithText("Print A4").assertHeightIsAtLeast(MinTouchTarget).performClick()
        compose.onNodeWithText("The checkerboard is ready").assertHeightIsAtLeast(MinTouchTarget).performClick()
        compose.onNodeWithText("Cancel").assertHeightIsAtLeast(MinTouchTarget)
        assertEquals(1 to 1, printed to ready)
        // Step titles are headings for TalkBack.
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).fetchSemanticsNodes().let {
            assertEquals(1, it.size)
        }
    }

    @Test
    fun step_two_reads_out_progress() {
        val shots = listOf(1, 0, 2, 0, 1, 1, 0, 0, 1)
        val board = listOf(Corner(0.35f, 0.35f), Corner(0.65f, 0.33f), Corner(0.67f, 0.6f), Corner(0.37f, 0.62f))
        show(Step.Fill(shots, board))
        compose.onRoot().captureRoboImage("src/test/screenshots/calibration-2.png")
        compose.onNodeWithContentDescription("Ultra-wide live view, 5 of 9 areas done").assertIsDisplayed()
        compose.onNodeWithText("6 shots taken automatically").assertIsDisplayed()
    }

    @Test
    fun step_three_uses_the_calibration() {
        var used = 0
        show(Step.Result(bendBefore = 0.021f, bendAfter = 0.0012f), onUse = { used++ })
        compose.onRoot().captureRoboImage("src/test/screenshots/calibration-3.png")
        compose.onNodeWithText("Try again").assertHeightIsAtLeast(MinTouchTarget)
        compose.onNodeWithText("Use calibration").assertHeightIsAtLeast(MinTouchTarget).performClick()
        assertEquals(1, used)
    }

    @Test
    fun a_curved_board_offers_only_trying_again() {
        // The phone's first fit on a curved monitor: 0.22 % → 0.18 %.
        show(Step.Result(bendBefore = 0.0022f, bendAfter = 0.0018f))
        compose.onNodeWithText("The lines did not straighten").assertIsDisplayed()
        compose.onNodeWithText("Try again").assertHeightIsAtLeast(MinTouchTarget)
        compose.onNodeWithText("Use calibration").assertDoesNotExist()
    }
}
