// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.legal

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.codeaiforge.calotype.pages.legal.model.Component
import com.codeaiforge.calotype.pages.legal.model.Licence
import com.codeaiforge.calotype.pages.legal.model.LicenceSet
import com.codeaiforge.calotype.pages.legal.ui.LegalScreen
import com.codeaiforge.calotype.pages.legal.ui.LicencesScreen
import com.codeaiforge.calotype.pages.legal.ui.LocationScreen
import com.codeaiforge.calotype.pages.legal.ui.RemoveOnShare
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

/** fsd-guide rule 7: TalkBack labels and 48 dp touch targets on the legal pages. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xxhdpi")
class LegalA11yTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun ledger_links_and_delete_confirmation() {
        var licences = false
        var deleted = false
        compose.setContent {
            CalotypeTheme { LegalScreen(onBack = {}, onLicences = { licences = true }, onDeleteAll = { deleted = true }) }
        }
        compose.onNodeWithText("Nothing, unless you turn it on.").assertIsDisplayed()
        compose.onNodeWithText("Internet access").assertIsDisplayed()
        compose.onNodeWithText("OFF").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/legal.png")
        compose.onNodeWithText("Open-source licences").assertHeightIsAtLeast(MinTouchTarget).performClick()
        assertTrue(licences)
        compose.onNodeWithText("Delete all app data").assertHeightIsAtLeast(MinTouchTarget).performClick()
        compose.onNodeWithText("Delete all app data?").assertIsDisplayed()
        compose.onNodeWithText("Delete everything").assertHeightIsAtLeast(MinTouchTarget).performClick()
        assertTrue(deleted)
        compose.onNodeWithContentDescription("Back").assertHeightIsAtLeast(MinTouchTarget)
    }

    @Test
    fun ledger_says_when_photos_get_a_place() {
        compose.setContent { CalotypeTheme { LegalScreen(onBack = {}, onLicences = {}, onDeleteAll = {}, locationOn = true) } }
        compose.onNodeWithText("IN THE FILE ONLY").assertIsDisplayed()
    }

    @Test
    fun location_explanation_asks_or_leaves_it_off() {
        val log = mutableListOf<String>()
        compose.setContent {
            CalotypeTheme {
                var remove by remember { mutableStateOf(true) }
                LocationScreen(
                    RemoveOnShare(remove) {
                        remove = it
                        log += "remove $it"
                    },
                    onContinue = { log += "continue" },
                    onNotNow = { log += "not now" }
                )
            }
        }
        compose.onNodeWithText("Add places to your photos?").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/location-18.png")
        compose.onNodeWithContentDescription("Remove place when sharing").assertIsOn().assertHeightIsAtLeast(MinTouchTarget).performClick()
        compose.onNodeWithContentDescription("Remove place when sharing").assertIsOff()
        compose.onNodeWithText("Continue to Android permission").assertHeightIsAtLeast(MinTouchTarget).assertHasClickAction().performClick()
        compose.onNodeWithText("Not now").assertHeightIsAtLeast(MinTouchTarget).performClick()
        assertEquals(listOf("remove false", "continue", "not now"), log)
    }

    @Test
    fun licences_list_components_and_show_the_text() {
        val set =
            LicenceSet(
                listOf(Component("rayon", "1.12.0", listOf("MIT#1")), Component("Activity", "1.13.0", listOf("Apache-2.0"))),
                mapOf(
                    "MIT#1" to Licence("MIT#1", "MIT License", "Permission is hereby granted"),
                    "Apache-2.0" to Licence("Apache-2.0", "Apache License 2.0", "TERMS")
                )
            )
        compose.setContent { CalotypeTheme { LicencesScreen(listOf("Image core (Rust)" to set), onBack = {}) } }
        compose.onNodeWithText("IMAGE CORE (RUST)").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/licences.png")
        compose.onNodeWithText("rayon 1.12.0").assertHeightIsAtLeast(MinTouchTarget).performClick()
        compose.onNodeWithText("MIT License\n\nPermission is hereby granted").assertIsDisplayed()
    }
}
