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
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.features.capturephoto.api.HEAT_BODY
import com.codeaiforge.calotype.features.capturephoto.api.HEAT_TITLE
import com.codeaiforge.calotype.features.capturephoto.api.HeatAlertCard
import com.codeaiforge.calotype.features.managestorage.api.FREE_DIALOG_CONFIRM
import com.codeaiforge.calotype.features.managestorage.api.FREE_DIALOG_TITLE
import com.codeaiforge.calotype.features.managestorage.api.FreeKeptFramesDialog
import com.codeaiforge.calotype.features.managestorage.api.STORAGE_DISMISS
import com.codeaiforge.calotype.features.managestorage.api.STORAGE_TITLE
import com.codeaiforge.calotype.features.managestorage.api.StorageAlertSheet
import com.codeaiforge.calotype.features.managestorage.api.StorageAlertState
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Figma screens 10 (Heat + storage) and 21 (Free kept raw frames): alerts announced, buttons 48 dp. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xxhdpi")
class SystemAlertsA11yTest {
    @get:Rule val compose = createComposeRule()

    private val gb = 1024L * 1024L * 1024L
    private val state = StorageAlertState(freeBytes = gb * 12 / 10, totalBytes = 12 * gb, keptBytes = gb * 21 / 10, keptPhotos = 41)

    @Composable
    private fun Screen(freed: () -> Unit = {}, dismissed: () -> Unit = {}) = CalotypeTheme {
        Box(Modifier.fillMaxSize().background(CalotypeColor.Surface4)) {
            HeatAlertCard(Modifier.align(Alignment.TopCenter).padding(horizontal = 12.dp, vertical = 52.dp))
            StorageAlertSheet(state, onFree = freed, onDismiss = dismissed, modifier = Modifier.align(Alignment.BottomCenter))
        }
    }

    @Test
    fun the_heat_alert_is_announced_and_only_its_title_is_a_heading() {
        compose.setContent { Screen() }
        compose
            .onNode(
                SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite) and
                    hasAnyDescendant(hasText(HEAT_TITLE))
            )
            .assertIsDisplayed()
        compose.onNodeWithText(HEAT_TITLE).assertIsDisplayed().assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        compose.onNodeWithText(HEAT_BODY).assertIsDisplayed().assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Heading))
        compose.onRoot().captureRoboImage("src/test/screenshots/viewfinder-heat-storage.png")
    }

    @Test
    fun the_storage_sheet_names_the_space_and_its_buttons_are_48_dp() {
        var freed = false
        var dismissed = false
        compose.setContent { Screen({ freed = true }, { dismissed = true }) }
        compose.onNodeWithText(STORAGE_TITLE).assertIsDisplayed()
        compose.onNode(
            hasText("Free ", substring = true) and hasClickAction()
        ).assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNode(hasText(STORAGE_DISMISS) and hasClickAction()).assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithContentDescription("Storage: ", substring = true).assertIsDisplayed()
        assertTrue(freed && dismissed)
    }

    @Test
    fun the_confirmation_says_what_is_lost_and_its_buttons_are_48_dp() {
        compose.setContent {
            CalotypeTheme {
                Box(Modifier.fillMaxSize().background(CalotypeColor.Surface4)) {
                    FreeKeptFramesDialog(state, onConfirm = {}, onDismiss = {})
                }
            }
        }
        compose.onNodeWithText(FREE_DIALOG_TITLE).assertIsDisplayed()
        compose.onNodeWithText("these 41 photos can no longer be re-developed", substring = true).assertIsDisplayed()
        compose.onNodeWithText(FREE_DIALOG_CONFIRM).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("Cancel").assertIsDisplayed()
    }
}
