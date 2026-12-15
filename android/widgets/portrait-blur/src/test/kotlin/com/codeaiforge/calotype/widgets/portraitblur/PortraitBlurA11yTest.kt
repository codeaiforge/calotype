// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.widgets.portraitblur

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme
import com.codeaiforge.calotype.widgets.portraitblur.api.PortraitBanner
import com.codeaiforge.calotype.widgets.portraitblur.api.PortraitBlurSlider
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #78, Figma 38:575: the blur slider's label, value and actions; the banner's words and announcement. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w390dp-h844dp-xxhdpi")
class PortraitBlurA11yTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun sliderAnnouncesBlurAndLook() {
        var f by mutableFloatStateOf(2.8f)
        compose.setContent { CalotypeTheme { PortraitBlurSlider(f, onChange = { f = it }) } }
        val slider = compose.onNodeWithContentDescription("Blur")
        slider.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "f/2.8 look"))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions))
        val more = slider.fetchSemanticsNode().config[SemanticsActions.CustomActions].first { it.label == "More blur" }
        compose.runOnUiThread { check(more.action()) }
        compose.waitForIdle()
        slider.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "f/2 look"))
        assertEquals(2f, f, 0f)
        val less = slider.fetchSemanticsNode().config[SemanticsActions.CustomActions].first { it.label == "Less blur" }
        compose.runOnUiThread { check(less.action()) }
        compose.waitForIdle()
        compose.runOnUiThread { check(less.action()) }
        compose.waitForIdle()
        assertEquals(4f, f, 0f)
    }

    @Test
    fun sliderStopsAtTheEnds() {
        var f by mutableFloatStateOf(1.4f)
        compose.setContent { CalotypeTheme { PortraitBlurSlider(f, onChange = { f = it }) } }
        val slider = compose.onNodeWithContentDescription("Blur")
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(99f) }
        assertEquals(1.4f, f, 0f)
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(0f) }
        assertEquals(8f, f, 0f)
    }

    @Test
    fun bannerShowsLabelText() {
        compose.setContent { CalotypeTheme { PortraitBanner() } }
        compose.onNodeWithText("Blur is added by the app · listed in the photo record").assertIsDisplayed()
        // Announced by TalkBack when it appears, once.
        compose.onNode(
            SemanticsMatcher("a live region") {
                it.config.getOrNull(SemanticsProperties.LiveRegion) != null
            }
        ).assertIsDisplayed()
    }

    @Test
    fun sliderShowsItsLabelAndValue() {
        compose.setContent { CalotypeTheme { PortraitBlurSlider(2.8f, onChange = {}) } }
        compose.onNodeWithText("Blur", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("f/2.8 look", useUnmergedTree = true).assertIsDisplayed()
    }
}
