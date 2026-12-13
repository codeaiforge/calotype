// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.lib

import android.view.KeyEvent

/**
 * Routes the volume keys from the activity to the one screen that wants them as a shutter (#102).
 * The viewfinder registers while it is shown; nobody else does, so the keys keep their usual
 * meaning everywhere else. The activity calls [handle] from `onKeyDown` / `onKeyUp`.
 */
object VolumeKeys {
    @Volatile private var handler: (() -> Unit)? = null

    /** Whether a screen has registered, so the keys are the shutter now. */
    val active: Boolean get() = handler != null

    fun isVolume(keyCode: Int) = keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN

    /** Sets the handler; returns what removes it again (only if it is still this one). */
    fun register(onPress: () -> Unit): () -> Unit {
        handler = onPress
        return { if (handler === onPress) handler = null }
    }

    /**
     * The activity's key filter: a volume key goes down to [handle] (repeats ignored), and its up
     * event is taken too while a handler is registered, so the system changes nothing on either.
     */
    fun dispatch(event: KeyEvent): Boolean = when {
        !isVolume(event.keyCode) -> false
        event.action == KeyEvent.ACTION_DOWN -> handle(event.keyCode, event.repeatCount)
        else -> active
    }

    /**
     * True when the key was taken (a volume key, with a handler registered): the system then
     * does not change the volume. A held key fires once ([repeat] > 0 is taken but ignored).
     */
    fun handle(keyCode: Int, repeat: Int = 0): Boolean {
        val h = handler
        if (h == null || !isVolume(keyCode)) return false
        if (repeat == 0) h()
        return true
    }
}
