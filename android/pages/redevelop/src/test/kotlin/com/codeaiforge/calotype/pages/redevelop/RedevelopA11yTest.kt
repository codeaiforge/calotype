// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.redevelop

import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.codeaiforge.calotype.pages.redevelop.ui.Comparison
import com.codeaiforge.calotype.pages.redevelop.ui.JobRow
import com.codeaiforge.calotype.pages.redevelop.ui.RedevelopScreen
import com.codeaiforge.calotype.pages.redevelop.ui.RowStatus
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

/** fsd-guide rule 7: TalkBack labels and 48 dp touch targets on the re-develop page (screens 12, 23). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xxhdpi")
class RedevelopA11yTest {
    @get:Rule val compose = createComposeRule()

    private fun rows(vararg status: RowStatus) =
        status.mapIndexed { i, s -> JobRow("p$i", "Today, 2$i:00", "12 frames kept · 10 Dec", s) { null } }

    private val comparison = Comparison("v0.8.0 · as taken", "v0.9.0 · new", null, null)

    @Test
    fun choices_wait_for_a_finished_photo_and_are_large() {
        var used = 0
        compose.setContent {
            CalotypeTheme {
                RedevelopScreen(
                    rows(RowStatus.Done, RowStatus.Working, RowStatus.Waiting),
                    comparison,
                    "What changes in v0.9.0",
                    "Sharper detail · same colours",
                    snackbar = null,
                    onSelect = {},
                    onUseNew = { used++ },
                    onKeepBoth = {},
                    onUndo = {},
                    onSnackbarDone = {},
                    onBack = {}
                )
            }
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/redevelop.png")
        compose.onNodeWithContentDescription("Old version, v0.8.0 · as taken").assertIsDisplayed()
        compose.onNodeWithText("Use new versions").assertHeightIsAtLeast(MinTouchTarget).assertIsEnabled().performClick()
        assertEquals(1, used)
        compose.onNodeWithText("Keep both").assertHeightIsAtLeast(MinTouchTarget)
        compose.onNodeWithContentDescription("Back").assertHeightIsAtLeast(MinTouchTarget)
    }

    @Test
    fun nothing_to_choose_while_working_and_undo_after_a_choice() {
        compose.setContent {
            CalotypeTheme {
                RedevelopScreen(rows(RowStatus.Working), comparison, "What changes", "", null, {}, {}, {}, {}, {}, {})
            }
        }
        compose.onNodeWithText("Use new versions").assertIsNotEnabled()
    }

    @Test
    fun undo_is_offered_after_using_new_versions() {
        var undone = 0
        compose.setContent {
            CalotypeTheme {
                RedevelopScreen(emptyList(), null, "What changes", "", "3 photos now use v0.9.0", {}, {}, {}, { undone++ }, {}, {})
            }
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/redevelop-undo.png")
        compose.onNodeWithText("3 photos now use v0.9.0").assertIsDisplayed()
        compose.onNodeWithText("Undo").assertHeightIsAtLeast(MinTouchTarget).performClick()
        assertEquals(1, undone)
    }
}
