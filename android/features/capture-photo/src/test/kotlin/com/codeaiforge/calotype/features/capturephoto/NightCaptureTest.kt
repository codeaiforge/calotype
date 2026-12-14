// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.capturephoto

import com.codeaiforge.calotype.features.capturephoto.api.NightCamera
import com.codeaiforge.calotype.features.capturephoto.api.NightCapture
import com.codeaiforge.calotype.features.capturephoto.api.NightState
import com.codeaiforge.calotype.features.capturephoto.api.asTaken
import com.codeaiforge.calotype.features.capturephoto.lib.settleRanOut
import com.codeaiforge.calotype.shared.camera.ManualStop
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.calotype_ffi.BurstExposurePlan

/** #76: Night's press → settle → exposure → photo, Stop, and leaving mid-exposure, on a fake camera. */
class NightCaptureTest {
    private fun plan(tripod: Boolean, exposureNs: ULong) = BurstExposurePlan(
        afterPress = true,
        exposureNs = exposureNs,
        iso = 400u,
        frames = 12u,
        aeExposureNs = 66_000_000u,
        aeIso = 6000u,
        motionDegS = if (tripod) 0.05f else 1.0f,
        oisOn = true,
        predictedBlurPx = 2f,
        predictedNoiseRatio = 0.2f,
        rule = if (tripod) "night, tripod: 12 frames in the 16 s budget" else "night, handheld: 12 frames in the 4 s budget",
        tripod = tripod,
        stoppedAfter = null
    )

    private val tripod = plan(tripod = true, exposureNs = 1_333_333_333u)
    private val handheld = plan(tripod = false, exposureNs = 333_333_333u)

    private class FakeCamera(
        var planned: BurstExposurePlan?,
        val replanned: BurstExposurePlan,
        val settles: suspend () -> Boolean = { true },
        val exposes: suspend (ManualStop) -> Int = { 12 }
    ) : NightCamera {
        var night: NightCapture? = null
        var held = false
        var heldWhileSettling = false
        val statesSeen = mutableListOf<NightState>()
        var exposedWith: BurstExposurePlan? = null
        var timeoutMs: Long? = null

        override fun acquire(): Boolean {
            held = true
            return true
        }

        override fun release() {
            held = false
        }

        override fun plan(handheld: Boolean) = if (handheld) replanned else planned

        override suspend fun settle(): Boolean {
            night?.state?.value?.let(statesSeen::add)
            heldWhileSettling = held
            return settles()
        }

        override suspend fun expose(plan: BurstExposurePlan, timeoutMs: Long, stop: ManualStop): Int {
            night?.state?.value?.let(statesSeen::add)
            exposedWith = plan
            this.timeoutMs = timeoutMs
            return exposes(stop)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After
    fun tearDown() = scope.cancel()

    private fun nightOn(camera: FakeCamera) = NightCapture(camera, scope).also { camera.night = it }

    private fun ended(night: NightCapture): NightState = runBlocking {
        withTimeout(5_000) { night.state.first { it is NightState.Done || it is NightState.Stopped || it is NightState.Failed } }
    }

    @Test
    fun a_refresh_without_a_plan_keeps_the_last_one() {
        // The camera has no frame result now and then (measured: every 1.5-2.5 s on the Redmi);
        // the pill and chips must not blink out each time.
        val camera = FakeCamera(tripod, handheld)
        val night = nightOn(camera)
        scope.launch { night.followPlan() }
        runBlocking { withTimeout(2_000) { night.state.first { it == NightState.Idle(tripod) } } }
        camera.planned = null
        runBlocking { delay(1_200) }
        assertEquals(NightState.Idle(tripod), night.state.value)
    }

    @Test
    fun a_tripod_shot_settles_then_exposes_sixteen_seconds_of_frames() {
        val camera = FakeCamera(tripod, handheld)
        val night = nightOn(camera)
        assertTrue(night.shoot())
        assertEquals(NightState.Done, ended(night))
        assertEquals(NightState.Settling, camera.statesSeen[0])
        assertTrue("no other shot may start during the settle wait", camera.heldWhileSettling)
        runBlocking { delay(100) }
        assertFalse(camera.held)
        val exposing = camera.statesSeen[1] as NightState.Exposing
        assertEquals(16_000L, exposing.totalMs)
        assertTrue(camera.exposedWith!!.tripod)
        // Settle wait (2 s at most) + 12 × exposure + 1.5 s.
        assertEquals(2_000L + 16_000L + 1_500L, camera.timeoutMs)
    }

    @Test
    fun a_settle_wait_that_runs_out_replans_handheld() {
        val camera = FakeCamera(tripod, handheld, settles = { false })
        val night = nightOn(camera)
        night.shoot()
        assertEquals(NightState.Done, ended(night))
        assertFalse(camera.exposedWith!!.tripod)
        assertEquals(4_000L, (camera.statesSeen[1] as NightState.Exposing).totalMs)
    }

    @Test
    fun stop_while_settling_takes_nothing() {
        val camera = FakeCamera(tripod, handheld, settles = { awaitCancellation() })
        val night = nightOn(camera)
        night.shoot()
        runBlocking { withTimeout(5_000) { night.state.first { it == NightState.Settling } } }
        night.stop()
        assertEquals(NightState.Stopped(0), ended(night))
        runBlocking { delay(100) }
        assertNull("no frames asked for", camera.exposedWith)
        assertFalse("the camera is free again", camera.held)
    }

    @Test
    fun stop_mid_exposure_keeps_the_frames_delivered() {
        val camera =
            FakeCamera(handheld, handheld, exposes = { stop ->
                while (!stop.stopped) delay(10)
                6
            })
        val night = nightOn(camera)
        night.shoot()
        runBlocking { withTimeout(5_000) { night.state.first { it is NightState.Exposing } } }
        night.stop()
        assertEquals(NightState.Stopped(6), ended(night))
    }

    @Test
    fun leaving_the_screen_mid_exposure_saves_nothing() {
        val camera = FakeCamera(handheld, handheld, exposes = { 0 })
        val night = nightOn(camera)
        night.shoot()
        assertEquals(NightState.Failed("Night photo stopped"), ended(night))
    }

    @Test
    fun a_stopped_shot_records_how_many_frames_it_kept() {
        assertEquals(6.toUByte(), asTaken(handheld, kept = 6, stopped = true).stoppedAfter)
        assertNull("a full sequence was not stopped", asTaken(handheld, kept = 12, stopped = false).stoppedAfter)
        assertNull("frames the camera held back are not a Stop", asTaken(handheld, kept = 11, stopped = false).stoppedAfter)
    }

    @Test
    fun a_settle_wait_that_ran_out_keeps_the_measured_motion_in_the_record() {
        // Re-planned with the motion floored at 0.26 so the core picks handheld; 0.1 was measured.
        val replanned = handheld.copy(motionDegS = 0.26f, predictedBlurPx = 2.6f)
        val p = settleRanOut(replanned, measured = 0.1f)
        assertEquals(0.1f, p.motionDegS)
        assertEquals(1.0f, p.predictedBlurPx, 1e-5f)
        assertTrue(p.rule, p.rule.endsWith("; the settle wait ran out"))
        assertFalse(p.tripod)
    }
}
