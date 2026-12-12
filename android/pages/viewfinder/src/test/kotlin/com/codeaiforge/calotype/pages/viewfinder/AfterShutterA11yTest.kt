// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.viewfinder

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.entities.overlaysettings.api.OverlaySettings
import com.codeaiforge.calotype.features.capturephoto.api.DevelopPhase
import com.codeaiforge.calotype.features.capturephoto.api.DevelopProgress
import com.codeaiforge.calotype.pages.viewfinder.api.WAIT_CAPTION
import com.codeaiforge.calotype.pages.viewfinder.ui.ViewfinderScreen
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme
import com.codeaiforge.calotype.widgets.processingcard.api.NextShotPill
import com.codeaiforge.calotype.widgets.processingcard.api.ProcessingCard
import com.codeaiforge.calotype.widgets.processingcard.api.READY_TEXT
import com.codeaiforge.calotype.widgets.processingcard.api.WAITING_TEXT
import com.codeaiforge.calotype.widgets.shutterbar.api.ShutterBar
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Figma screen 7 (After the shutter): the processing card and status pill, for TalkBack too. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xxhdpi")
class AfterShutterA11yTest {
    @get:Rule val compose = createComposeRule()

    private val progress = DevelopProgress(frames = 9, elapsedMs = 800, fraction = 0.6f, phase = DevelopPhase.Merge)

    @Composable
    private fun Screen(waits: Boolean) = CalotypeTheme {
        ViewfinderScreen(
            OverlaySettings(),
            {},
            message = null,
            action = null,
            top = { NextShotPill(developing = true, waits = waits) },
            bottom = {
                ShutterBar(
                    enabled = !waits,
                    status = if (waits) WAIT_CAPTION else "Keep shooting. Photos finish in the background.",
                    onShutter = {},
                    onOpenPhotos = {},
                    processing = progress.fraction,
                    pending = 2,
                    disabledReason = WAITING_TEXT
                )
            }
        ) {
            Box(Modifier.fillMaxSize().background(CalotypeColor.Surface4))
            ProcessingCard(progress, Modifier.align(Alignment.BottomCenter).padding(12.dp))
        }
    }

    @Test
    fun the_processing_card_reads_as_one_progress_bar_and_the_pill_is_announced() {
        compose.setContent { Screen(waits = false) }
        compose
            .onNodeWithContentDescription("Combining 9 frames, merging")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(0.6f, 0f..1f)))
            .assertIsDisplayed()
        compose
            .onNodeWithText(READY_TEXT, useUnmergedTree = true)
            .assertIsDisplayed()
        compose
            .onNodeWithText(READY_TEXT)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        compose.onRoot().captureRoboImage("src/test/screenshots/viewfinder-after-shutter.png")
    }

    @Test
    fun a_shot_that_has_to_wait_says_why() {
        compose.setContent { Screen(waits = true) }
        compose.onNodeWithText(WAITING_TEXT).assertIsDisplayed()
        compose.onNodeWithText(WAIT_CAPTION).assertIsDisplayed()
        compose
            .onNodeWithContentDescription("Take photo")
            .assertIsNotEnabled()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, WAITING_TEXT))
        compose.onRoot().captureRoboImage("src/test/screenshots/viewfinder-after-shutter-waiting.png")
    }
}
