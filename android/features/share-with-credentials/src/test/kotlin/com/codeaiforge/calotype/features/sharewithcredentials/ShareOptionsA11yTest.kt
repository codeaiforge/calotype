// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.sharewithcredentials

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.codeaiforge.calotype.features.sharewithcredentials.api.ShareChoices
import com.codeaiforge.calotype.features.sharewithcredentials.api.ShareOptions
import com.codeaiforge.calotype.features.sharewithcredentials.api.ShareOptionsSheet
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

/** fsd-guide rule 7: Share options (screen 29) reads its choices and every target is 48 dp. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xxhdpi")
class ShareOptionsA11yTest {
    @get:Rule val compose = createComposeRule()

    private fun show(rawBytes: Long?, log: MutableList<String>, hasLocation: Boolean = false) {
        compose.setContent {
            var options by remember { mutableStateOf(ShareOptions()) }
            CalotypeTheme {
                Box(Modifier.fillMaxSize().background(CalotypeColor.Black)) {
                    Box(Modifier.align(Alignment.BottomCenter).background(CalotypeColor.Surface1)) {
                        ShareOptionsSheet(
                            ShareChoices(options, rawBytes, hasLocation),
                            onOptions = { options = it },
                            onCancel = { log += "cancel" },
                            onShare = { log += "share $options" }
                        )
                    }
                }
            }
        }
    }

    @Test
    fun choices_are_read_and_large_and_heic_turns_the_record_off() {
        val log = mutableListOf<String>()
        show(rawBytes = 24_800_000, log)
        compose.onNodeWithText("Share photo").assertIsDisplayed()
        compose.onNodeWithText("Adds about 25 MB").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/share-options-29.png")
        compose.onNodeWithText("JPEG").assertIsSelected().assertHeightIsAtLeast(MinTouchTarget)
        compose.onNodeWithContentDescription("Include RAW (DNG)").assertIsOff().assertHeightIsAtLeast(MinTouchTarget)
        compose.onNodeWithContentDescription("Attach photo record").assertIsOn().assertHeightIsAtLeast(MinTouchTarget)
        for (label in listOf("Cancel", "Share")) compose.onNodeWithText(label).assertHeightIsAtLeast(MinTouchTarget)

        compose.onNodeWithText("HEIC · smaller").performClick().assertIsSelected()
        compose.onNodeWithContentDescription("Attach photo record").assertIsOff()
        compose.onNodeWithText("JPEG only: turning it on shares a JPEG").assertIsDisplayed()
        compose.onNodeWithContentDescription("Include RAW (DNG)").performClick()
        compose.onNodeWithText("Share").performClick()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(listOf("share ${ShareOptions(heic = true, includeRaw = true, attachRecord = false)}", "cancel"), log)
    }

    @Test
    fun without_kept_raw_frames_there_is_no_raw_choice() {
        show(rawBytes = null, mutableListOf())
        compose.onNodeWithText("Attach photo record").assertIsDisplayed()
        compose.onNodeWithText("Include RAW (DNG)").assertDoesNotExist()
        compose.onNodeWithText("Remove location").assertDoesNotExist()
    }

    @Test
    fun a_photo_with_a_place_offers_remove_location_on_by_default() {
        val log = mutableListOf<String>()
        show(rawBytes = 24_800_000, log, hasLocation = true)
        compose.onNodeWithText("From the shared copy only").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/share-options-29-location.png")
        compose.onNodeWithContentDescription("Remove location").assertIsOn().assertHeightIsAtLeast(MinTouchTarget).performClick()
        compose.onNodeWithContentDescription("Remove location").assertIsOff()
        compose.onNodeWithText("Share").performClick()
        assertEquals(listOf("share ${ShareOptions(removeLocation = false)}"), log)
    }
}
