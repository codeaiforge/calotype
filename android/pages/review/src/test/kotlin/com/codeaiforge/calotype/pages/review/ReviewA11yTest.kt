// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.review

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.codeaiforge.calotype.entities.processingrecord.api.RecordSummary
import com.codeaiforge.calotype.pages.review.ui.ReviewScreen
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

/** fsd-guide rule 7: TalkBack labels and 48 dp touch targets on the review page. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xxhdpi")
class ReviewA11yTest {
    @get:Rule val compose = createComposeRule()

    private val summary =
        RecordSummary(
            framesCaptured = 12,
            framesMerged = 12,
            exposureNs = 8_333_333,
            iso = 400,
            processingMs = 4180.0,
            learnedWhiteBalance = false,
            globalTone = true,
            generative = false,
            referenceIndex = 3,
            credentials = RecordSummary.Credentials(strongBox = false)
        )

    private fun flat(color: Color): ImageBitmap {
        val image = ImageBitmap(300, 400)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(300f, 400f)) { drawRect(color) }
        return image
    }

    @Test
    fun review_is_labelled_and_large_enough() {
        var back = false
        var edited = false
        compose.setContent {
            CalotypeTheme {
                ReviewScreen("Today, 09:28", flat(Color(0xFF3A3A40)), flat(Color(0xFF6A6A70)), summary, onBack = {
                    back = true
                }, onDelete = {}, onEdit = { edited = true })
            }
        }
        compose.onNodeWithText("Today, 09:28").assertIsDisplayed()
        compose.onNodeWithText("12 RAW").assertIsDisplayed()
        compose.onNodeWithText("4.2 s on device").assertIsDisplayed()
        // The comparison is a slider for TalkBack.
        compose.onNodeWithContentDescription("Compare single frame and merged photo")
            .performSemanticsAction(SemanticsActions.SetProgress) { it(0.25f) }
        compose.onRoot().captureRoboImage("src/test/screenshots/review.png")
        for (label in listOf("Edit", "Delete", "Full record ›")) {
            compose.onNodeWithText(label).assertHeightIsAtLeast(MinTouchTarget)
        }
        compose.onNodeWithContentDescription("Back").assertWidthIsAtLeast(MinTouchTarget).performClick()
        assertTrue(back)
        compose.onNodeWithText("Edit").performClick()
        assertTrue(edited)
    }

    /** Screen 37 (#83): the frames could not be combined; the sharpest frame was kept. */
    @Test
    fun merge_failed_says_so_and_keeps_its_targets() {
        val fallback = summary.copy(
            framesCaptured = 9,
            framesMerged = 1,
            processingMs = 1400.0,
            mergeFailed = "mismatched_frames"
        )
        compose.setContent {
            CalotypeTheme {
                ReviewScreen(
                    "Today, 21:52",
                    // A kept-one-frame photo has no "before" (#83): the frame is the photo.
                    null,
                    flat(Color(0xFF2E2E34)),
                    fallback,
                    onBack = {},
                    onDelete = {},
                    mergeFailed = true
                )
            }
        }
        // One TalkBack stop for the banner, title and body together: a heading, announced.
        compose.onNode(hasText("Frames could not be combined", substring = true) and isHeading())
            .assertIsDisplayed()
            .assertTextContains("We kept the sharpest single frame.")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        compose.onNodeWithText("1 of 9 (merge failed)").assertIsDisplayed()
        // The banner sits above the photo: its label stays visible, and there is no comparison.
        compose.onNodeWithText("Not merged").assertIsDisplayed()
        compose.onNodeWithText("The single-frame comparison is not available for this photo").assertIsDisplayed()
        compose.onNodeWithContentDescription("Compare single frame and photo, not merged").assertDoesNotExist()
        compose.onRoot().captureRoboImage("src/test/screenshots/review-merge-failed.png")
        for (label in listOf("Edit", "Delete", "Full record ›")) {
            compose.onNodeWithText(label).assertHeightIsAtLeast(MinTouchTarget)
        }
        compose.onNodeWithContentDescription("Back").assertWidthIsAtLeast(MinTouchTarget)
        // The full record gives the core's reason.
        compose.onNodeWithText("Full record ›").performClick()
        compose.onNodeWithText("Not combined · kept the sharpest frame").assertIsDisplayed()
        compose.onNodeWithText("The camera changed mode during the burst, so the frames did not match.").assertIsDisplayed()
    }

    @Test
    fun trashed_photo_offers_undo() {
        var undone = false
        compose.setContent {
            CalotypeTheme {
                ReviewScreen("Today, 09:28", null, null, summary, onBack = {}, onDelete = {}, trashed = true, onUndo = {
                    undone =
                        true
                })
            }
        }
        compose.onNodeWithText("Photo moved to trash").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/review-trashed.png")
        compose.onNodeWithText("Undo").assertHeightIsAtLeast(MinTouchTarget).performClick()
        assertTrue(undone)
    }

    @Test
    fun record_sheet_lists_the_steps_and_delete_goes_to_trash() {
        var deleted = false
        compose.setContent {
            CalotypeTheme { ReviewScreen("Today, 09:28", null, null, summary, onBack = {}, onDelete = { deleted = true }) }
        }
        compose.onNodeWithText("The single-frame comparison is not available for this photo").assertIsDisplayed()
        compose.onNodeWithText("Full record ›").performClick()
        compose.onNodeWithText("How this photo was made").assertIsDisplayed()
        compose.onNodeWithText("No generative AI").assertIsDisplayed()
        compose.onNodeWithText("Main camera, 1/120 s, ISO 400").assertIsDisplayed()
        compose.onNodeWithText("Content Credentials attached").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/review-record.png")
        compose.onNodeWithText("Close").performClick()
        // Delete is recoverable: no dialog, it goes straight to the trash (Figma rule).
        compose.onNodeWithText("Delete").performClick()
        assertTrue(deleted)
    }
}
