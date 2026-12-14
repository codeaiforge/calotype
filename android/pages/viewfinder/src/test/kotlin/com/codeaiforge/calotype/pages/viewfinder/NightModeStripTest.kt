// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.viewfinder

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import com.codeaiforge.calotype.pages.viewfinder.ui.rememberGyroscopeSeen
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** #76: the steadiness reading drops out now and then; Night must not leave the strip with it. */
@RunWith(RobolectricTestRunner::class)
class NightModeStripTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun night_stays_once_the_gyroscope_has_reported() {
        var reading: Float? by mutableStateOf(null)
        var seen = false
        compose.setContent { seen = rememberGyroscopeSeen(reading != null) }
        reading = 0.8f
        compose.waitForIdle()
        reading = null
        compose.waitForIdle()
        assertTrue(seen)
    }
}
