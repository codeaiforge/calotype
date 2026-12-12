// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.help

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import com.codeaiforge.calotype.pages.help.model.ANSWERS
import com.codeaiforge.calotype.pages.help.model.SUPPORT
import com.codeaiforge.calotype.pages.help.ui.HelpScreen
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme
import com.codeaiforge.calotype.shared.ui.theme.MinTouchTarget
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** fsd-guide rule 7: How Calotype works (screen 43) reads well with TalkBack and with large text. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xxhdpi")
class HelpA11yTest {
    @get:Rule val compose = createComposeRule()

    private val heading = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)

    @Test
    fun title_and_every_question_are_headings_in_reading_order() {
        var back = 0
        compose.setContent { CalotypeTheme { HelpScreen(onBack = { back++ }) } }
        compose.onRoot().captureRoboImage("src/test/screenshots/help-43.png")
        val headings = compose.onAllNodes(heading).fetchSemanticsNodes().map { it.config[SemanticsProperties.Text].joinToString() }
        assertEquals(listOf("How it works") + ANSWERS.map { it.question }, headings)
        compose.onNodeWithContentDescription("Back").assertHeightIsAtLeast(MinTouchTarget).performClick()
        assertEquals(1, back)
    }

    @Test
    fun twice_the_text_size_still_shows_every_answer_whole() {
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale = 2f)) { CalotypeTheme { HelpScreen(onBack = {}) } }
        }
        ANSWERS.forEach { compose.onNodeWithText(it.answer).performScrollTo().assertIsDisplayed() }
        compose.onNodeWithText(SUPPORT).performScrollTo().assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/help-43-large-text.png")
    }

    @Test
    fun no_answer_claims_what_the_app_does_not_do() {
        val text = ANSWERS.joinToString(" ") { it.question + " " + it.answer }
        // Old Figma copy: develop takes ~4 s, zoom never adds multi-frame detail, no online features yet.
        listOf("about a second", "comes from several frames", "online feature").forEach { assertFalse(it, text.contains(it)) }
    }
}
