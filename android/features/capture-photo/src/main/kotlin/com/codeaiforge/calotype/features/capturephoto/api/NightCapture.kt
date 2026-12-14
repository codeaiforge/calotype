// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.capturephoto.api

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.codeaiforge.calotype.entities.processingrecord.api.CaptureMode
import com.codeaiforge.calotype.features.capturephoto.lib.planExposure
import com.codeaiforge.calotype.shared.camera.CameraController
import com.codeaiforge.calotype.shared.camera.ManualStop
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import uniffi.calotype_ffi.BurstExposurePlan
import uniffi.calotype_ffi.nightTripodDegS

/** The settle wait after a tripod press (#76): at or under the core's tripod limit ([nightTripodDegS]) for 0.5 s, 2 s at most. */
private const val SETTLE_HOLD_NS = 500_000_000L
private const val SETTLE_MAX_MS = 2_000L

/** A sequence may take this much longer than its frames before it is given up (as Photo's). */
private const val NIGHT_SLACK_MS = 1_500L

/** The chips follow the live plan this often while idle; the countdown ticks this often. */
private const val PLAN_REFRESH_MS = 500L
private const val TICK_MS = 250L

/** How long the end of a shot (done, stopped, failed) shows before the plan is back. */
private const val END_SHOWN_MS = 2_000L

private const val NS_PER_MS = 1_000_000L
private const val NIGHT_STOPPED = "Night photo stopped"
private const val COULD_NOT = "Could not take the photo. Try again."

/** Where a Night shot is (Figma screen 3, node 4:149). */
sealed interface NightState {
    /** Waiting for the press; [plan] is what a press now would take (the chips), null before the first frame. */
    data class Idle(val plan: BurstExposurePlan?) : NightState

    /** On a tripod, waiting for the press's shake to die away. */
    data object Settling : NightState

    /** Frames are being taken: [elapsedMs] of [totalMs], about [frames] delivered. */
    data class Exposing(val elapsedMs: Long, val totalMs: Long, val frames: Int, val plan: BurstExposurePlan) : NightState

    /** The frames went to develop (CapturePhoto's status follows it). */
    data object Done : NightState

    /** Stop pressed: [kept] frames went to develop, 0 when too few had arrived. */
    data class Stopped(val kept: Int) : NightState

    data class Failed(val message: String) : NightState
}

/** The camera as Night uses it; [CapturePhoto] and [CameraController] in the app, a fake in tests. */
internal interface NightCamera {
    /** Holds the camera for a Night shot from the press (no other shot starts meanwhile); false when busy or short of memory. */
    fun acquire(): Boolean

    /** Ends the hold [acquire] took. */
    fun release()

    /** Night's plan from the motion now; [handheld] after the settle wait ran out. */
    fun plan(handheld: Boolean): BurstExposurePlan?

    /** True once the phone is still after the press, false after [SETTLE_MAX_MS]. */
    suspend fun settle(): Boolean

    /** Takes [plan]'s frames and hands them to develop; how many, 0 for none. */
    suspend fun expose(plan: BurstExposurePlan, timeoutMs: Long, stop: ManualStop): Int
}

/**
 * [plan] as taken: a sequence the user [stopped] after [kept] frames says so in the record
 * ("stopped_after"); frames the camera held back are only "got n of 12" ([measured]).
 */
internal fun asTaken(plan: BurstExposurePlan, kept: Int, stopped: Boolean): BurstExposurePlan =
    if (stopped && kept < plan.frames.toInt()) plan.copy(stoppedAfter = kept.toUByte()) else plan

private fun totalMs(plan: BurstExposurePlan): Long = (plan.frames.toLong() * plan.exposureNs.toLong() + NS_PER_MS / 2) / NS_PER_MS

/**
 * Night (#76, M12): on the press, Night's plan; on a tripod, the settle wait first (redone
 * handheld if it never settles); then the frames, which develop like any photo. [stop] ends the
 * shot: before the frames, nothing is taken; during them, the frames delivered are kept.
 */
class NightCapture internal constructor(private val camera: NightCamera, private val scope: CoroutineScope) {
    private val mutableState = MutableStateFlow<NightState>(NightState.Idle(null))
    val state: StateFlow<NightState> = mutableState.asStateFlow()

    private var job: Job? = null
    private var manualStop: ManualStop? = null

    private val busy: Boolean get() = state.value == NightState.Settling || state.value is NightState.Exposing

    /** Starts a shot; false when one is running, the camera is not ready or there is no plan yet. */
    fun shoot(): Boolean {
        if (busy || !camera.acquire()) return false
        val plan = camera.plan(handheld = false)
        if (plan == null) {
            camera.release()
            return false
        }
        val stop = ManualStop().also { manualStop = it }
        mutableState.value = if (plan.tripod) NightState.Settling else NightState.Exposing(0, totalMs(plan), 0, plan)
        // Released however the shot ends, even cancelled before it ran.
        job = scope.launch { run(plan, stop) }.apply { invokeOnCompletion { camera.release() } }
        return true
    }

    /** Stop exposure: while settling, nothing is taken; while exposing, the frames delivered are kept. */
    fun stop() {
        when (state.value) {
            NightState.Settling -> {
                job?.cancel()
                end(NightState.Stopped(0))
            }
            is NightState.Exposing -> manualStop?.stop()
            else -> Unit
        }
    }

    /** Keeps the idle plan current for the chips; runs while the screen shows Night. */
    internal suspend fun followPlan() {
        while (scope.isActive) {
            // The camera has no frame result now and then: the last plan stays rather than blink out.
            val idle = state.value as? NightState.Idle
            // Only over that idle state: a shot that started meanwhile is not overwritten.
            if (idle != null) mutableState.compareAndSet(idle, NightState.Idle(camera.plan(handheld = false) ?: idle.plan))
            delay(PLAN_REFRESH_MS)
        }
    }

    private suspend fun run(first: BurstExposurePlan, stop: ManualStop) {
        var plan = first
        if (plan.tripod && !camera.settle()) plan = camera.plan(handheld = true) ?: return end(NightState.Failed(COULD_NOT))
        val total = totalMs(plan)
        mutableState.value = NightState.Exposing(0, total, 0, plan)
        val ticker = scope.launch { tick(plan, total) }
        val kept =
            try {
                camera.expose(plan, SETTLE_MAX_MS + total + NIGHT_SLACK_MS, stop)
            } finally {
                ticker.cancel()
            }
        end(
            when {
                stop.stopped -> NightState.Stopped(kept)
                kept == 0 -> NightState.Failed(NIGHT_STOPPED)
                else -> NightState.Done
            }
        )
    }

    private suspend fun tick(plan: BurstExposurePlan, total: Long) {
        val start = SystemClock.elapsedRealtime()
        val frameMs = (plan.exposureNs.toLong() / NS_PER_MS).coerceAtLeast(1)
        while (true) {
            delay(TICK_MS)
            val elapsed = (SystemClock.elapsedRealtime() - start).coerceAtMost(total)
            val now = state.value as? NightState.Exposing ?: return
            mutableState.value = now.copy(elapsedMs = elapsed, frames = (elapsed / frameMs).toInt().coerceAtMost(plan.frames.toInt()))
        }
    }

    /** Shows [ended], then the plan again. */
    private fun end(ended: NightState) {
        mutableState.value = ended
        scope.launch {
            delay(END_SHOWN_MS)
            if (state.value === ended) mutableState.value = NightState.Idle(camera.plan(handheld = false))
        }
    }
}

/**
 * Night for a camera screen: photos develop through the screen's [capture] (its status, its
 * queue), their records naming [CaptureMode.Night]. The plan follows the hand while [active].
 */
@Composable
fun rememberNightCapture(capture: CapturePhoto, camera: CameraController, active: Boolean = true): NightCapture {
    val scope = rememberCoroutineScope()
    val night =
        remember(capture, camera) {
            NightCapture(
                object : NightCamera {
                    override fun acquire() = capture.acquireNight()

                    override fun release() = capture.releaseNight()

                    override fun plan(handheld: Boolean) = planExposure(camera, afterPressOn = true, night = true, handheld = handheld)

                    override suspend fun settle() = camera.awaitStill(nightTripodDegS(), SETTLE_HOLD_NS, SETTLE_MAX_MS * NS_PER_MS)

                    override suspend fun expose(plan: BurstExposurePlan, timeoutMs: Long, stop: ManualStop) =
                        capture.night(plan, timeoutMs, stop)
                },
                scope
            )
        }
    // The chips' plan only while Night shows ([active]): no gyroscope reads or rule calls in Photo.
    LaunchedEffect(night, active) { if (active) night.followPlan() }
    return night
}
