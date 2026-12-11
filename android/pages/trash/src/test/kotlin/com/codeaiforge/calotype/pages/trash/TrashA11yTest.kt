// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.trash

import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.codeaiforge.calotype.pages.trash.ui.TrashActions
import com.codeaiforge.calotype.pages.trash.ui.TrashScreen
import com.codeaiforge.calotype.pages.trash.ui.TrashTile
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

/** fsd-guide rule 7: TalkBack labels and 48 dp touch targets on Recently deleted (screen 27). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xxhdpi")
class TrashA11yTest {
    @get:Rule val compose = createComposeRule()

    private val tiles = listOf(29, 12, 1).mapIndexed { i, d -> TrashTile("p$i", "Today, 09:0$i", d) { null } }

    @Test
    fun tiles_say_days_left_restore_needs_no_confirmation_delete_for_good_does() {
        val log = mutableListOf<String>()
        compose.setContent {
            CalotypeTheme {
                TrashScreen(
                    tiles,
                    TrashActions(
                        onBack = {},
                        onRestore = { log += "restore $it" },
                        onDeleteForGood = { log += "delete $it" },
                        onRestoreAll = { log += "restore all" },
                        onDeleteAll = { log += "delete all" }
                    )
                )
            }
        }
        compose.onNodeWithText("Recently deleted").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/trash-27.png")
        compose.onNodeWithContentDescription("Back").assertHeightIsAtLeast(MinTouchTarget)
        compose.onNodeWithText("Restore all").assertHeightIsAtLeast(MinTouchTarget).performClick()
        compose.onNodeWithText("Delete all").assertHeightIsAtLeast(MinTouchTarget).performClick()
        compose.onNodeWithText("Delete 3 photos for good?").assertIsDisplayed()
        compose.onNodeWithText("Delete for good").performClick()
        compose.onNodeWithContentDescription("Deleted photo, Today, 09:02, 1 day left")
            .assertHeightIsAtLeast(MinTouchTarget)
        assertEquals(listOf("restore all", "delete all"), log)
    }

    @Test
    fun empty_trash_says_so() {
        compose.setContent { CalotypeTheme { TrashScreen(emptyList(), TrashActions({}, {}, {}, {}, {})) } }
        compose.onNodeWithText("Nothing here.").assertIsDisplayed()
    }
}
