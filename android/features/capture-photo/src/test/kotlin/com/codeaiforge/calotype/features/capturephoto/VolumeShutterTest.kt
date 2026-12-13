// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.capturephoto

import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import com.codeaiforge.calotype.features.capturephoto.api.VolumeShutter
import com.codeaiforge.calotype.shared.lib.VolumeKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** #102: the volume key shoots only when the shutter is ready, and is the shutter only while previewing. */
@RunWith(RobolectricTestRunner::class)
class VolumeShutterTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun doesNotFireWhenNotReadyButStillTakesTheKey() {
        var taken = 0
        compose.setContent { VolumeShutter(active = true, ready = false) { taken++ } }
        assertTrue(VolumeKeys.handle(KeyEvent.KEYCODE_VOLUME_UP))
        assertEquals(0, taken)
    }

    @Test
    fun firesWhenReady() {
        var taken = 0
        compose.setContent { VolumeShutter(active = true, ready = true) { taken++ } }
        assertTrue(VolumeKeys.handle(KeyEvent.KEYCODE_VOLUME_DOWN))
        assertEquals(1, taken)
    }

    @Test
    fun notPreviewingLeavesTheKeysToTheSystem() {
        var taken = 0
        compose.setContent { VolumeShutter(active = false, ready = true) { taken++ } }
        assertFalse(VolumeKeys.handle(KeyEvent.KEYCODE_VOLUME_DOWN))
        assertEquals(0, taken)
    }

    @Test
    fun followsThePreviewingState() {
        var active by mutableStateOf(false)
        compose.setContent { VolumeShutter(active = active, ready = true) { } }
        assertFalse(VolumeKeys.active)
        active = true
        compose.waitForIdle()
        assertTrue(VolumeKeys.active)
        active = false
        compose.waitForIdle()
        assertFalse(VolumeKeys.active)
    }
}
