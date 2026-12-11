// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.gallery

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.codeaiforge.calotype.pages.gallery.ui.GalleryFilters
import com.codeaiforge.calotype.pages.gallery.ui.GalleryScreen
import com.codeaiforge.calotype.pages.gallery.ui.GallerySelection
import com.codeaiforge.calotype.pages.gallery.ui.KeptSummary
import com.codeaiforge.calotype.pages.gallery.ui.PhotoKind
import com.codeaiforge.calotype.pages.gallery.ui.SelectionActions
import com.codeaiforge.calotype.pages.gallery.ui.Tile
import com.codeaiforge.calotype.pages.gallery.ui.TrashEntry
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

/** fsd-guide rule 7: TalkBack labels and 48 dp touch targets on the Photos page. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xxhdpi")
class GalleryA11yTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun tiles_are_labelled_large_and_open_their_photo() {
        var opened: String? = null
        val tiles = (1..7).map { Tile("p$it", "Photo, Today, 09:0$it") { null } }
        compose.setContent { CalotypeTheme { GalleryScreen(tiles, onBack = {}, onOpen = { opened = it }) } }
        compose.onNodeWithText("Photos").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/gallery.png")
        compose.onNodeWithContentDescription("Photo, Today, 09:03").assertHeightIsAtLeast(MinTouchTarget).performClick()
        assertEquals("p3", opened)
        compose.onNodeWithContentDescription("Back").assertHeightIsAtLeast(MinTouchTarget)
        compose.onAllNodesWithContentDescription("Recently deleted", substring = true).assertCountEquals(0)
    }

    @Test
    fun trash_button_appears_while_the_trash_holds_photos() {
        var opened = false
        val tiles = (1..3).map { Tile("p$it", "Photo, Today, 09:0$it") { null } }
        compose.setContent {
            CalotypeTheme { GalleryScreen(tiles, onBack = {}, onOpen = {}, trash = TrashEntry(2) { opened = true }) }
        }
        compose.onNodeWithContentDescription("Recently deleted, 2 photos").assertWidthIsAtLeast(MinTouchTarget).performClick()
        assertTrue(opened)
    }

    @Test
    fun selection_state_is_announced_and_actions_are_large() {
        val tiles = (1..6).map { Tile("p$it", "Photo, Today, 09:0$it") { null } }
        var selected by mutableStateOf(setOf<String>())
        compose.setContent {
            CalotypeTheme {
                GalleryScreen(
                    tiles,
                    onBack = {},
                    onOpen = {},
                    selection =
                    GallerySelection(
                        keys = selected,
                        keptSelected = 0,
                        onToggle = { k -> selected = if (k in selected) selected - k else selected + k },
                        onAll = { selected = tiles.map { it.key }.toSet() },
                        onClose = { selected = emptySet() },
                        actions = SelectionActions(onShare = {}, onFreeKept = {}, onDelete = {})
                    )
                )
            }
        }
        compose.onAllNodesWithContentDescription(tiles[0].label)[0].performTouchInput { longClick() }
        compose.onNodeWithText("1 selected").assertIsDisplayed()
        compose.onAllNodesWithContentDescription(tiles[0].label)[0]
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Selected"))
        compose.onAllNodesWithContentDescription(tiles[1].label)[0].performClick()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Selected"))
        compose.onNodeWithText("2 selected").assertIsDisplayed()
        for (label in listOf("Share", "Free raw frames", "Delete", "Select all")) {
            compose.onNodeWithText(label).assertHeightIsAtLeast(MinTouchTarget)
        }
        compose.onNodeWithContentDescription("Stop selecting").assertWidthIsAtLeast(MinTouchTarget)
        compose.onNodeWithText("Select all").performClick()
        assertEquals(tiles.size, selected.size)
        compose.onNodeWithContentDescription("Stop selecting").performClick()
        assertTrue(selected.isEmpty())
    }

    /** Screen 26 from a fixed state: no gestures, so no animation frame differs between machines. */
    @Test
    fun selection_screenshot() {
        val tiles = (1..6).map { Tile("p$it", "Photo, Today, 09:0$it") { null } }
        compose.setContent {
            CalotypeTheme {
                GalleryScreen(
                    tiles,
                    onBack = {},
                    onOpen = {},
                    selection =
                    GallerySelection(
                        keys = setOf("p1", "p2"),
                        keptSelected = 0,
                        onToggle = {},
                        onAll = {},
                        onClose = {},
                        actions = SelectionActions(onShare = {}, onFreeKept = {}, onDelete = {})
                    )
                )
            }
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/gallery-select-26.png")
    }

    @Test
    fun filters_are_large_and_announce_which_is_selected() {
        val tiles = (1..5).map { Tile("p$it", "Photo, Today, 09:0$it") { null } }
        var filter by mutableStateOf<PhotoKind?>(null)
        compose.setContent {
            CalotypeTheme {
                GalleryScreen(tiles, onBack = {}, onOpen = {}, filters = GalleryFilters(PhotoKind.entries, filter) { filter = it })
            }
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/gallery-filters.png")
        compose.onNodeWithText("All").assertIsSelected()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Selected"))
        for (label in listOf("All", "RAW", "Assist")) {
            compose.onNodeWithText(label).assertHeightIsAtLeast(MinTouchTarget).assertWidthIsAtLeast(MinTouchTarget)
        }
        compose.onNodeWithText("Assist").assertIsNotSelected().performClick()
        assertEquals(PhotoKind.Assist, filter)
        compose.onNodeWithText("Assist").assertIsSelected()
        compose.onNodeWithText("All").assertIsNotSelected()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Not selected"))
    }

    @Test
    fun without_kinds_there_is_no_filter_row() {
        val tiles = (1..3).map { Tile("p$it", "Photo $it") { null } }
        compose.setContent {
            CalotypeTheme { GalleryScreen(tiles, onBack = {}, onOpen = {}, filters = GalleryFilters(emptyList(), null) {}) }
        }
        compose.onAllNodesWithText("All").assertCountEquals(0)
    }

    @Test
    fun without_photos_it_says_so() {
        compose.setContent { CalotypeTheme { GalleryScreen(emptyList(), onBack = {}, onOpen = {}) } }
        compose.onNodeWithText("No photos yet. Photos you take appear here.").assertIsDisplayed()
    }

    @Test
    fun redevelop_banner_and_kept_frames_footer_are_large_and_confirm_before_freeing() {
        var redevelop = 0
        var freed = 0
        val kept = KeptSummary(redevelopable = 3, whatChanged = "The new version: sharper detail.", size = "2.1 GB", photos = 41)
        val tiles = (1..4).map { Tile("p$it", "Photo $it") { null } }
        compose.setContent {
            CalotypeTheme {
                GalleryScreen(tiles, onBack = {}, onOpen = {}, kept = kept, onRedevelop = { redevelop++ }, onFreeKept = { freed++ })
            }
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/gallery-kept.png")
        compose.onNodeWithText("3 photos can be re-developed").assertIsDisplayed()
        compose.onNodeWithText("Re-develop").assertHeightIsAtLeast(MinTouchTarget).performClick()
        assertEquals(1, redevelop)
        compose.onNodeWithText("Kept raw frames: 2.1 GB").assertIsDisplayed()
        compose.onNodeWithText("Manage").assertHeightIsAtLeast(MinTouchTarget).performClick()
        // Irreversible: nothing is freed before the dialog's confirm.
        assertEquals(0, freed)
        compose.onNodeWithText("Delete frames").performClick()
        assertEquals(1, freed)
    }
}
