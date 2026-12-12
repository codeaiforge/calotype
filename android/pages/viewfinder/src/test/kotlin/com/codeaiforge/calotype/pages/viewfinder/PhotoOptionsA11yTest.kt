// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.viewfinder

import android.util.Size
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.codeaiforge.calotype.entities.camerasession.api.PhotoAspect
import com.codeaiforge.calotype.entities.camerasession.api.SelfTimer
import com.codeaiforge.calotype.pages.viewfinder.ui.PhotoOptionsSheet
import com.codeaiforge.calotype.pages.viewfinder.ui.resolutionText
import com.codeaiforge.calotype.shared.camera.SensorResolution
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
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

/** Photo options (Figma screen 33, #73): labelled 48 dp choices, selection announced, honest resolution. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xxhdpi")
class PhotoOptionsA11yTest {
    @get:Rule val compose = createComposeRule()

    /** The reference phone: 4000 × 3000 RAW; its 108 MP mode is in no public characteristic. */
    private val redmi = SensorResolution(Size(4000, 3000), larger = null, largerRawOpen = false)

    @Test
    fun choices_are_large_labelled_selectable_and_all_settings_opens() {
        var aspect by mutableStateOf(PhotoAspect.Classic)
        var timer by mutableStateOf(SelfTimer.Off)
        var settings = false
        compose.setContent {
            CalotypeTheme {
                Box(Modifier.background(CalotypeColor.Surface1)) {
                    PhotoOptionsSheet(aspect, { aspect = it }, timer, { timer = it }, redmi, onAllSettings = { settings = true })
                }
            }
        }
        compose.onNode(hasText("Photo options") and isHeading()).assertIsDisplayed()
        compose.onNodeWithText("12 MP · 4000 × 3000 RAW").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/photo-options.png")

        compose.onNodeWithText("4:3").assertIsSelected()
        for (label in listOf("4:3", "16:9", "1:1", "Off", "3 s", "10 s")) {
            compose.onNodeWithText(label).assertWidthIsAtLeast(MinTouchTarget).assertHeightIsAtLeast(MinTouchTarget)
        }
        compose.onNodeWithText("16:9").assertIsNotSelected().performClick()
        assertEquals(PhotoAspect.Wide, aspect)
        compose.onNodeWithText("16:9").assertIsSelected()
        compose.onNodeWithText("10 s").performClick()
        assertEquals(SelfTimer.Long, timer)

        compose.onNodeWithText("All settings ›").assertHasClickAction().assertHeightIsAtLeast(MinTouchTarget).performClick()
        assertTrue(settings)
    }

    @Test
    fun resolution_says_only_what_the_camera_reports() {
        assertEquals(
            "12 MP · 4000 × 3000 RAW" to "The largest RAW this camera gives apps; no larger size is offered.",
            resolutionText(redmi)
        )
        val hidden = SensorResolution(Size(4000, 3000), larger = Size(12000, 9000), largerRawOpen = false)
        assertEquals(
            "12 MP · binned from the 108 MP sensor" to "108 MP is not open to apps on this phone, so it is not offered.",
            resolutionText(hidden)
        )
        val open = SensorResolution(Size(4080, 3072), larger = Size(8160, 6144), largerRawOpen = true)
        assertEquals("Calotype does not use the 50 MP mode yet, so it is not offered.", resolutionText(open).second)
    }
}
