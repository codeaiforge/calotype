// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.codeaiforge.calotype.entities.processingrecord.api.RecordSummary
import com.codeaiforge.calotype.pages.viewer.ui.ViewerActions
import com.codeaiforge.calotype.pages.viewer.ui.ViewerBars
import com.codeaiforge.calotype.pages.viewer.ui.ViewerScreen
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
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

/** fsd-guide rule 7: TalkBack reads screen 25's date, record line and actions; 48 dp targets. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xxhdpi")
class ViewerA11yTest {
    @get:Rule val compose = createComposeRule()

    private val summary =
        RecordSummary(9, 9, 8_333_333, 400, 4180.0, learnedWhiteBalance = false, globalTone = false, generative = false, referenceIndex = 0)

    @Test
    fun date_record_line_and_actions_are_read_and_large() {
        var shared = false
        var edited = false
        compose.setContent {
            CalotypeTheme {
                ViewerScreen(
                    bars = ViewerBars("Today, 21:52", summary, position = 2, count = 41, zoom = 100),
                    actions = ViewerActions({}, {}, { shared = true }, { edited = true }, {}, {}, {}),
                    trashed = false,
                    message = null
                ) {
                    Box(Modifier.fillMaxSize().background(CalotypeColor.Surface5).semantics { contentDescription = "Photo, Today, 21:52" })
                }
            }
        }
        compose.onNodeWithText("Today, 21:52").assertIsDisplayed()
        compose.onNodeWithText("9 frames merged · no detail invented").assertIsDisplayed()
        compose.onNodeWithText("100% · actual pixels").assertIsDisplayed()
        compose.onNodeWithContentDescription("Photo 3 of 41").assertIsDisplayed()
        for (label in listOf("Before and after", "Back")) {
            compose.onNodeWithContentDescription(label).assertWidthIsAtLeast(MinTouchTarget).assertHeightIsAtLeast(MinTouchTarget)
        }
        for (label in listOf("Share", "Edit", "Delete", "Record ›")) {
            compose.onNodeWithText(label).assertHeightIsAtLeast(MinTouchTarget)
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/viewer-25.png")
        compose.onNodeWithText("Share").performClick()
        assertTrue(shared)
        compose.onNodeWithText("Edit").performClick()
        assertTrue(edited)
    }
}
