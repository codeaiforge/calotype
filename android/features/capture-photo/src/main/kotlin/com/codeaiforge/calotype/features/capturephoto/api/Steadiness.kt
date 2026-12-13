// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.capturephoto.api

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.codeaiforge.calotype.shared.camera.CameraController
import com.codeaiforge.calotype.shared.lib.VolumeKeys
import kotlinx.coroutines.delay

private const val POLL_MS = 100L

/**
 * The shutter ring's steadiness, 0..1, or null without a gyroscope (#102, docs/tests/steadiness.md):
 * polled every 100 ms while the screen is resumed, from the last 0.3 s of the gyroscope.
 */
@Composable
fun rememberSteadiness(camera: CameraController): State<Float?> {
    val owner = LocalLifecycleOwner.current
    return produceState<Float?>(null, camera, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                value = camera.steadiness()
                delay(POLL_MS)
            }
        }
    }
}

/**
 * Makes the volume keys (up or down) the shutter while this is composed and the camera is
 * [active] (previewing, so the shutter can become ready); otherwise the keys keep changing the
 * volume. [onShutter] is the on-screen shutter's own action and runs only when [ready]; a key that
 * finds the shutter not ready is still taken, so the volume does not change under the finger.
 */
@Composable
fun VolumeShutter(active: Boolean, ready: Boolean, onShutter: () -> Unit) {
    val isReady by rememberUpdatedState(ready)
    val action by rememberUpdatedState(onShutter)
    DisposableEffect(active) {
        val off = if (active) VolumeKeys.register { if (isReady) action() } else ({})
        onDispose(off)
    }
}
