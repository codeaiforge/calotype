// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.capturephoto.api

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.codeaiforge.calotype.features.capturephoto.lib.awaitFreshFrames as awaitFresh
import com.codeaiforge.calotype.shared.camera.CameraController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch

private const val SECOND_MS = 1_000L

/** The ring refills in ~0.4 s at 30 fps; a night exposure or a capture still copying takes longer. */
private const val FRESH_FRAMES_WAIT_MS = 2_000L

/** What the self-timer needs of the camera screen's capture; a fake in tests. */
internal interface TimerShot {
    /** Empties the ring and waits for fresh frames. */
    suspend fun awaitFreshFrames()

    /** Takes the photo ([portrait]: Portrait's f-number, else null); false if it could not be taken. */
    fun take(portrait: Float?): Boolean
}

/**
 * The self-timer (Figma screen 32): counts down, then takes the photo from frames that arrived
 * after the countdown ended. The zero-shutter-lag ring is emptied when the count reaches zero and
 * refilled before [CapturePhoto.capture], so no frame from the countdown is merged.
 */
class SelfTimerCapture internal constructor(private val shot: TimerShot, private val scope: CoroutineScope) {
    private val mutableRemaining = MutableStateFlow<Int?>(null)
    private val mutableRunning = MutableStateFlow(false)
    private var job: Job? = null

    /** Seconds left while counting down; null otherwise. */
    val remaining: StateFlow<Int?> = mutableRemaining.asStateFlow()

    /** From the start of the countdown until the frames are taken (or it is cancelled). */
    val running: StateFlow<Boolean> = mutableRunning.asStateFlow()

    /** Counts [seconds] down, then takes the photo ([portrait]: Portrait's f-number); [onTaken] gets whether it was taken. */
    fun start(seconds: Int, portrait: Float? = null, onTaken: (Boolean) -> Unit = {}) {
        cancel()
        mutableRunning.value = true
        job =
            scope.launch {
                try {
                    for (left in seconds downTo 1) {
                        mutableRemaining.value = left
                        delay(SECOND_MS)
                    }
                    mutableRemaining.value = null
                    shot.awaitFreshFrames()
                    onTaken(shot.take(portrait))
                } finally {
                    // A cancelled countdown was already reset by cancel(), maybe followed by a new one.
                    if (job === coroutineContext.job) {
                        job = null
                        mutableRemaining.value = null
                        mutableRunning.value = false
                    }
                }
            }
    }

    /**
     * The shutter with the self-timer set to [seconds]: cancels a running countdown, else takes the
     * photo now (Off, 0 s) or starts counting down. [portrait] is Portrait's f-number, else null.
     * [onTaken] gets whether a photo was taken.
     */
    fun shutter(seconds: Int, portrait: Float? = null, onTaken: (Boolean) -> Unit) {
        when {
            running.value -> cancel()
            seconds <= 0 -> onTaken(shot.take(portrait))
            else -> start(seconds, portrait, onTaken)
        }
    }

    /** Stops the countdown (the shutter tapped again, the screen left); nothing is taken. */
    fun cancel() {
        job?.cancel()
        job = null
        mutableRemaining.value = null
        mutableRunning.value = false
    }
}

/** The self-timer for [capture]; the countdown stops when the screen pauses or leaves the composition. */
@Composable
fun rememberSelfTimer(capture: CapturePhoto, camera: CameraController): SelfTimerCapture {
    val scope = rememberCoroutineScope()
    val timer =
        remember(capture, camera) {
            SelfTimerCapture(
                object : TimerShot {
                    override suspend fun awaitFreshFrames() {
                        awaitFresh(camera.frames, FRESH_FRAMES_WAIT_MS)
                    }

                    override fun take(portrait: Float?) = capture.capture(portrait)
                },
                scope
            )
        }
    // A new capture (the mode changed) gets a new timer: the old countdown must not fire on the old capture.
    DisposableEffect(timer) { onDispose { timer.cancel() } }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { timer.cancel() }
    return timer
}
