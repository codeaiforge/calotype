// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.gallery

import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.codeaiforge.calotype.pages.gallery.ui.GalleryScreen
import com.codeaiforge.calotype.pages.gallery.ui.Tile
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
    }

    @Test
    fun without_photos_it_says_so() {
        compose.setContent { CalotypeTheme { GalleryScreen(emptyList(), onBack = {}, onOpen = {}) } }
        compose.onNodeWithText("No photos yet. Photos you take appear here.").assertIsDisplayed()
    }
}
