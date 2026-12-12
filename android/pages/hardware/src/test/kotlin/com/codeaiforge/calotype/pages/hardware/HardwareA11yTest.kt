// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.hardware

import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.codeaiforge.calotype.pages.hardware.ui.HardwareScreen
import com.codeaiforge.calotype.shared.camera.CameraFacts
import com.codeaiforge.calotype.shared.hardware.DisplayFacts
import com.codeaiforge.calotype.shared.hardware.Gpu
import com.codeaiforge.calotype.shared.hardware.Hardware
import com.codeaiforge.calotype.shared.hardware.Memory
import com.codeaiforge.calotype.shared.hardware.Performance
import com.codeaiforge.calotype.shared.hardware.Sensors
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

/** fsd-guide rule 7: TalkBack labels and 48 dp touch targets on the debug Hardware page. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xxhdpi")
class HardwareA11yTest {
    @get:Rule val compose = createComposeRule()

    /** The Redmi Note 14 5G as docs/device-notes and #108 / #110 describe it. */
    private val redmi =
        Hardware(
            cameras =
            listOf(
                CameraFacts("0", "back", "LEVEL_3", true, true, true, false, false, 24f),
                CameraFacts("1", "front", "FULL", true, false, false, false, false, 26f),
                CameraFacts("2", "back", "LEVEL_3", true, true, false, false, false, 16f)
            ),
            gpu = Gpu(vulkanLevel = 1, vulkanVersion = "1.3.0", coreBackend = "vulkan", coreAdapter = "PowerVR BXM-8-256"),
            display = DisplayFacts(listOf("HDR10", "HLG", "HDR10+"), 1000f, hdrSdrRatioAvailable = true),
            sensors = Sensors(gyroscope = true, gyroscopeMaxHz = 400),
            performance = Performance(thermalHeadroom = true, performanceHint = true),
            memory = Memory(totalRamMb = 7_600, memoryClassMb = 256, lowRamDevice = false, cpuCores = 8)
        )

    @Test
    fun rows_read_as_one_label_and_back_is_large() {
        var back = false
        compose.setContent { CalotypeTheme { HardwareScreen(redmi, onBack = { back = true }) } }
        compose.onNodeWithText("HDR10, HLG, HDR10+").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/hardware.png")
        compose.onNodeWithText("Gyroscope").assertHeightIsAtLeast(MinTouchTarget)
        compose.onNodeWithText("not known yet").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").assertHeightIsAtLeast(MinTouchTarget).performClick()
        assertTrue(back)
    }

    @Test
    fun probing_shows_a_placeholder() {
        compose.setContent { CalotypeTheme { HardwareScreen(null, onBack = {}) } }
        compose.onNodeWithText("Probing…").assertIsDisplayed()
    }
}
