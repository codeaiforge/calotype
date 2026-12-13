// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.lib

import android.view.KeyEvent
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** #102: the volume keys are a shutter only while the viewfinder has registered. */
@RunWith(RobolectricTestRunner::class)
class VolumeKeysTest {
    private val offs = mutableListOf<() -> Unit>()

    private fun register(onPress: () -> Unit) = VolumeKeys.register(onPress).also { offs += it }

    @After
    fun unregister() = offs.reversed().forEach { it() }

    private fun key(action: Int, code: Int = KeyEvent.KEYCODE_VOLUME_DOWN, repeat: Int = 0) = KeyEvent(0, 0, action, code, repeat)

    @Test
    fun upAndDownTakeOnePhoto() {
        var taken = 0
        register { taken++ }
        assertTrue(VolumeKeys.handle(KeyEvent.KEYCODE_VOLUME_UP))
        assertTrue(VolumeKeys.handle(KeyEvent.KEYCODE_VOLUME_DOWN))
        assertEquals(2, taken)
    }

    @Test
    fun aHeldKeyDoesNotRepeatTheShutter() {
        var taken = 0
        register { taken++ }
        VolumeKeys.handle(KeyEvent.KEYCODE_VOLUME_DOWN, repeat = 0)
        assertTrue(VolumeKeys.handle(KeyEvent.KEYCODE_VOLUME_DOWN, repeat = 3))
        assertEquals(1, taken)
    }

    @Test
    fun otherKeysAreNotTaken() {
        var taken = 0
        register { taken++ }
        assertFalse(VolumeKeys.handle(KeyEvent.KEYCODE_BACK))
        assertEquals(0, taken)
    }

    @Test
    fun withoutAHandlerTheSystemKeepsTheKey() {
        assertFalse(VolumeKeys.handle(KeyEvent.KEYCODE_VOLUME_UP))
        assertFalse(VolumeKeys.dispatch(key(KeyEvent.ACTION_DOWN)))
        assertFalse(VolumeKeys.dispatch(key(KeyEvent.ACTION_UP)))
    }

    @Test
    fun leavingTheScreenUnregisters() {
        var taken = 0
        register { taken++ }()
        assertFalse(VolumeKeys.handle(KeyEvent.KEYCODE_VOLUME_UP))
        assertEquals(0, taken)
    }

    @Test
    fun anOldScreenDoesNotRemoveTheNewOnesHandler() {
        var second = 0
        val offFirst = register { }
        register { second++ }
        offFirst()
        assertTrue(VolumeKeys.handle(KeyEvent.KEYCODE_VOLUME_UP))
        assertEquals(1, second)
    }

    @Test
    fun theActivityFilterTakesDownOnceAndSwallowsUp() {
        var taken = 0
        register { taken++ }
        assertTrue(VolumeKeys.dispatch(key(KeyEvent.ACTION_DOWN)))
        assertEquals(1, taken)
        assertTrue(VolumeKeys.dispatch(key(KeyEvent.ACTION_DOWN, repeat = 2)))
        assertEquals(1, taken)
        assertTrue(VolumeKeys.dispatch(key(KeyEvent.ACTION_UP)))
        assertEquals(1, taken)
        assertFalse(VolumeKeys.dispatch(key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)))
    }
}
