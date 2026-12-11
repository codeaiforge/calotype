// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.storage

import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.codeaiforge.calotype.entities.burst.api.KeepPeriod
import com.codeaiforge.calotype.pages.storage.ui.KeptRow
import com.codeaiforge.calotype.pages.storage.ui.StorageActions
import com.codeaiforge.calotype.pages.storage.ui.StorageScreen
import com.codeaiforge.calotype.pages.storage.ui.StorageState
import com.codeaiforge.calotype.pages.storage.ui.StorageUsage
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

/** fsd-guide rule 7: TalkBack labels and 48 dp touch targets on Storage (screen 28). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xxhdpi")
class StorageA11yTest {
    @get:Rule val compose = createComposeRule()

    private val rows =
        listOf(15 to "180 MB", 15 to "176 MB", 15 to "170 MB", 12 to "140 MB", 9 to "96 MB").mapIndexed { i, (f, s) ->
            KeptRow("p$i", "Today, 09:0$i", f, s) { null }
        }

    private fun state(photos: Int = 41) = StorageState(
        StorageUsage(
            size = if (photos == 0) "0 B" else "2.1 GB",
            photos = photos,
            freeOnPhone = "1.2 GB",
            otherShare = 0.62f,
            keptShare = if (photos == 0) 0f else 0.28f
        ),
        period = KeepPeriod.SEVEN_DAYS,
        expiring = mapOf(KeepPeriod.ONE_DAY to 12),
        largest = if (photos == 0) emptyList() else rows
    )

    private fun show(state: StorageState, log: MutableList<String>) = compose.setContent {
        CalotypeTheme {
            StorageScreen(
                state,
                StorageActions(
                    onBack = {},
                    onPeriod = { log += "period $it" },
                    onFree = { log += "free $it" },
                    onFreeAll = { log += "free all" }
                )
            )
        }
    }

    @Test
    fun targets_are_large_labelled_and_freeing_asks_once() {
        val log = mutableListOf<String>()
        show(state(), log)
        compose.onNodeWithText("2.1 GB").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/storage-28.png")
        compose.onNodeWithContentDescription("Back").assertHeightIsAtLeast(MinTouchTarget)
        compose.onNodeWithText("7 days").assertHeightIsAtLeast(MinTouchTarget).assertIsSelected()
        compose.onNodeWithContentDescription("Free raw frames, Today, 09:00")
            .assertHeightIsAtLeast(MinTouchTarget)
            .assertWidthIsAtLeast(MinTouchTarget)
            .performClick()
        compose.onNodeWithText("Delete this photo’s raw frames?").assertIsDisplayed()
        compose.onNodeWithText("Delete frames").performClick()
        compose.onNodeWithText("Free all 2.1 GB").assertHeightIsAtLeast(MinTouchTarget).performClick()
        compose.onNodeWithText("Delete kept raw frames?").assertIsDisplayed()
        compose.onNodeWithText("Delete frames").performClick()
        assertEquals(listOf("free p0", "free all"), log)
    }

    @Test
    fun a_longer_period_applies_at_once_a_shorter_one_that_deletes_frames_asks() {
        val log = mutableListOf<String>()
        show(state(), log)
        compose.onNodeWithText("Until I delete").assertHeightIsAtLeast(MinTouchTarget).performClick()
        assertEquals(listOf("period UNTIL_DELETED"), log)
        compose.onNodeWithText("1 day").performClick()
        compose.onNodeWithText("Keep raw frames for 1 day?").assertIsDisplayed()
        assertEquals(1, log.size)
        compose.onNodeWithText("Delete frames").performClick()
        assertEquals(listOf("period UNTIL_DELETED", "period ONE_DAY"), log)
    }

    @Test
    fun nothing_kept_has_no_free_all() {
        show(state(photos = 0), mutableListOf())
        compose.onNodeWithText("kept raw frames · 0 photos · 1.2 GB free on phone").assertIsDisplayed()
        compose.onNodeWithText("Free all 0 B").assertDoesNotExist()
    }
}
