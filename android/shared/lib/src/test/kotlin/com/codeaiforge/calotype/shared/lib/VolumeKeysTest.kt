// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.lib

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #102: the volume keys are a shutter only while the viewfinder has registered. */
class VolumeKeysTest {
    @Test
    fun upAndDownTakeOnePhoto() {
        var taken = 0
        val off = VolumeKeys.register { taken++ }
        assertTrue(VolumeKeys.handle(KeyEvent.KEYCODE_VOLUME_UP))
        assertTrue(VolumeKeys.handle(KeyEvent.KEYCODE_VOLUME_DOWN))
        assertEquals(2, taken)
        off()
    }

    @Test
    fun aHeldKeyDoesNotRepeatTheShutter() {
        var taken = 0
        val off = VolumeKeys.register { taken++ }
        VolumeKeys.handle(KeyEvent.KEYCODE_VOLUME_DOWN, repeat = 0)
        assertTrue(VolumeKeys.handle(KeyEvent.KEYCODE_VOLUME_DOWN, repeat = 3))
        assertEquals(1, taken)
        off()
    }

    @Test
    fun otherKeysAreNotTaken() {
        var taken = 0
        val off = VolumeKeys.register { taken++ }
        assertFalse(VolumeKeys.handle(KeyEvent.KEYCODE_BACK))
        assertEquals(0, taken)
        off()
    }

    @Test
    fun withoutAHandlerTheSystemKeepsTheKey() {
        assertFalse(VolumeKeys.handle(KeyEvent.KEYCODE_VOLUME_UP))
    }

    @Test
    fun leavingTheScreenUnregisters() {
        var taken = 0
        val off = VolumeKeys.register { taken++ }
        off()
        assertFalse(VolumeKeys.handle(KeyEvent.KEYCODE_VOLUME_UP))
        assertEquals(0, taken)
    }

    @Test
    fun anOldScreenDoesNotRemoveTheNewOnesHandler() {
        var second = 0
        val offFirst = VolumeKeys.register { }
        val offSecond = VolumeKeys.register { second++ }
        offFirst()
        assertTrue(VolumeKeys.handle(KeyEvent.KEYCODE_VOLUME_UP))
        assertEquals(1, second)
        offSecond()
    }
}
