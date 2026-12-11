// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.editinanotherapp

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.codeaiforge.calotype.features.editinanotherapp.api.EditInAnotherAppSheet
import com.codeaiforge.calotype.features.editinanotherapp.api.EditorApp
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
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

/** fsd-guide rule 7: Edit in another app (screen 39) reads its apps and every target is 48 dp. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xxhdpi")
class EditInAnotherAppA11yTest {
    @get:Rule val compose = createComposeRule()

    private fun show(apps: List<EditorApp>, picked: MutableList<String>) {
        compose.setContent {
            CalotypeTheme {
                Box(Modifier.fillMaxSize().background(CalotypeColor.Black)) {
                    Box(Modifier.align(Alignment.BottomCenter).background(CalotypeColor.Surface1)) {
                        EditInAnotherAppSheet(apps, onPick = { picked += it?.label ?: "chooser" }, onCancel = { picked += "cancel" })
                    }
                }
            }
        }
    }

    @Test
    fun apps_and_the_chooser_are_read_and_large() {
        val picked = mutableListOf<String>()
        show(listOf("Google Photos", "Snapseed", "Lightroom").map { EditorApp(it, icon = null, component = null) }, picked)
        compose.onNodeWithText("Edit in another app").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/edit-in-another-app-39.png")
        for (label in listOf("Google Photos", "Snapseed", "Lightroom", "Choose another app…", "Cancel")) {
            compose.onNode(hasText(label) and hasClickAction()).assertHeightIsAtLeast(MinTouchTarget)
        }
        compose.onNodeWithText("Snapseed").performClick()
        compose.onNodeWithText("Choose another app…").performClick()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(listOf("Snapseed", "chooser", "cancel"), picked)
    }

    @Test
    fun with_no_editor_it_says_so_and_offers_only_cancel() {
        show(emptyList(), mutableListOf())
        compose.onNodeWithText("No app on this phone edits photos. Install a photo editor, then try again.").assertIsDisplayed()
        compose.onNodeWithText("Choose another app…").assertDoesNotExist()
        compose.onNodeWithText("Cancel").assertHeightIsAtLeast(MinTouchTarget)
    }
}
