// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.assist

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.pages.assist.ui.AssistResultScreen
import com.codeaiforge.calotype.pages.assist.ui.AssistScreen
import com.codeaiforge.calotype.pages.assist.ui.AssistState
import com.codeaiforge.calotype.pages.assist.ui.Cue
import com.codeaiforge.calotype.pages.assist.ui.FaceFrame
import com.codeaiforge.calotype.pages.assist.ui.ResultText
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** fsd-guide rule 7: TalkBack and touch targets on Assist (Figma screens 5 and 15). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xxhdpi")
class AssistA11yTest {
    @get:Rule val compose = createComposeRule()

    /** The card is a live region: TalkBack reads guidance and descriptions as they change. */
    private val liveRegion = SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion)

    @Test
    fun guidance_is_read_out_and_every_control_is_large() {
        var described = 0
        var shots = 0
        compose.setContent {
            CalotypeTheme {
                AssistScreen(
                    AssistState(
                        "Move the phone left",
                        "One face, left of centre. Light is good.",
                        Cue.Left,
                        FaceFrame(0.18f, 0.28f, 0.53f, 0.7f, aspect = 0.75f),
                        voiceAndHaptics = true,
                        autoShoot = true
                    ),
                    onDescribe = { described++ },
                    onAutoShoot = {},
                    onShutter = { shots++ }
                )
            }
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/assist-5.png")
        compose.onNodeWithText("Move the phone left", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Move the phone left").assert(liveRegion)
        compose.onNodeWithText("Describe scene").assertHeightIsAtLeast(64.dp).performClick()
        compose.onNodeWithText("Auto-shoot: on").assertHeightIsAtLeast(64.dp)
        compose.onNodeWithContentDescription("Shutter").assertHeightIsAtLeast(96.dp).performClick()
        assertEquals(1, described)
        assertEquals(1, shots)
    }

    @Test
    fun the_description_says_what_is_sure_and_what_is_not() {
        var read = 0
        compose.setContent {
            CalotypeTheme {
                AssistResultScreen(
                    photo = null,
                    text = ResultText("One person, smiling, face in the centre. In focus.", "The background looks mostly white."),
                    onBack = {},
                    onReadAgain = { read++ },
                    onShare = {},
                    onTakeAnother = {}
                )
            }
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/assist-15.png")
        compose.onNodeWithText("SURE", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("NOT SURE", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("One person, smiling, face in the centre. In focus.").assert(liveRegion)
        compose.onNodeWithText("Read again").assertHeightIsAtLeast(64.dp).performClick()
        compose.onNodeWithText("Share").assertHeightIsAtLeast(64.dp)
        compose.onNodeWithText("Take another").assertHeightIsAtLeast(64.dp)
        compose.onNodeWithText("‹ Camera").assertHeightIsAtLeast(48.dp)
        // Asking a question needs the online path (#57): not offered yet.
        compose.onNodeWithText("Ask a question").assertDoesNotExist()
        assertEquals(1, read)
    }
}
