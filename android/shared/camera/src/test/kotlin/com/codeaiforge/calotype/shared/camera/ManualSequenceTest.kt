// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.camera

import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** #97: a manual sequence on a fake camera, which frames make a burst, and the manual request. */
@RunWith(RobolectricTestRunner::class)
class ManualSequenceTest {
    private enum class Ends { Complete, Abort, Never, SwitchCamera, Disconnect, NotStarted, Stop, StopBeforeAFrame }

    /** A camera that starts the sequence, reports two frames at 1000 and 1150 ns, and ends as told. */
    private class FakeHost(private val ends: Ends, val stop: ManualStop? = null, private val ring: List<Long> = emptyList()) :
        SequenceHost {
        var current: Any? = Any()
        var aborted = false
        var finished = false
        var takenFrom: Long? = null
        var arrivedAtTake = 0L
        override val rawArrived = MutableStateFlow(0L)

        override suspend fun start(exposureNs: Long, iso: Int, count: Int, progress: SequenceProgress): Any? {
            if (ends == Ends.NotStarted) return null
            val started = current
            if (ends == Ends.StopBeforeAFrame) {
                stop?.stop()
                return started
            }
            progress.started(1150)
            progress.started(1000)
            // The camera holds the last image back until the stream is flushed.
            rawArrived.value = 1000
            when (ends) {
                Ends.Complete -> progress.completed()
                Ends.Abort -> progress.aborted()
                Ends.SwitchCamera -> {
                    current = Any()
                    progress.aborted()
                }
                Ends.Disconnect -> {
                    current = null
                    progress.aborted()
                }
                Ends.Stop -> {
                    stop?.stop()
                    // The frame being exposed at the Stop arrives a moment later.
                    Thread {
                        Thread.sleep(50)
                        rawArrived.value = 1150
                    }.start()
                }
                else -> Unit
            }
            return started
        }

        override fun session(): Any? = current

        override fun delivered(fromNs: Long): Int = ring.count { it >= fromNs }

        var staleUntil = -1L

        override suspend fun abort(staleUntilNs: Long) {
            staleUntil = staleUntilNs
            aborted = true
        }

        var flushedAfter: Long? = null

        override fun flush(afterNs: Long) {
            flushedAfter = afterNs
            rawArrived.value = 1150
        }

        override fun take(fromNs: Long): TakenFrames {
            takenFrom = fromNs
            arrivedAtTake = rawArrived.value
            return noFrames()
        }

        override fun finish() {
            finished = true
        }
    }

    private fun run(host: FakeHost) = runBlocking { runManualSequence(host, 150_000_000, 3000, 12, timeoutMs = 50, host.stop) }

    /** The sequence's frames start at 1000 and 1150 ns (see [FakeHost.start]), 167 ms apart after. */
    private fun sequenceFrames(n: Int) = (0 until n).map { 1000L + it * 150L }

    private fun stopped(delivered: Int, stale: List<Long> = emptyList()): FakeHost {
        val host = FakeHost(Ends.Stop, ManualStop(), stale + sequenceFrames(delivered))
        // A long timeout: Stop, not the timer, ends the sequence.
        runBlocking { runManualSequence(host, 150_000_000, 3000, 12, timeoutMs = 10_000, host.stop) }
        return host
    }

    @Test
    fun stop_keeps_delivered_frames() {
        val host = stopped(delivered = 6)
        assertEquals("the frames delivered are taken", 1000L, host.takenFrom)
        assertEquals("after the frame being exposed arrived", 1150L, host.arrivedAtTake)
        // What is still in flight is aborted, not waited for.
        assertTrue(host.aborted)
        assertNull(host.flushedAfter)
        assertTrue(host.finished)
    }

    @Test
    fun stop_below_minimum_keeps_nothing() {
        val host = stopped(delivered = 2)
        assertNull(host.takenFrom)
        assertTrue(host.aborted)
        assertTrue(host.finished)
    }

    @Test
    fun preview_frames_still_in_flight_do_not_count_towards_the_minimum() {
        // Two RAW frames of the repeating request landed after the ring was emptied.
        val host = stopped(delivered = 2, stale = listOf(900L, 950L))
        assertNull(host.takenFrom)
        assertTrue(host.aborted)
    }

    @Test
    fun stop_before_the_first_frame_started_keeps_nothing() {
        val host = FakeHost(Ends.StopBeforeAFrame, ManualStop(), ring = listOf(900L, 950L, 980L, 990L))
        runBlocking { runManualSequence(host, 150_000_000, 3000, 12, timeoutMs = 10_000, host.stop) }
        assertNull("the ring's preview frames are not Night's", host.takenFrom)
        assertTrue(host.finished)
    }

    @Test
    fun abort_still_keeps_nothing() {
        val host = FakeHost(Ends.SwitchCamera, ManualStop(), sequenceFrames(6))
        assertEquals(0, run(host).count)
        assertNull(host.takenFrom)
    }

    @Test
    fun a_stop_before_the_sequence_starts_still_ends_it() {
        val stop = ManualStop().apply { stop() }
        val host = FakeHost(Ends.Never, stop)
        val started = System.nanoTime()
        runBlocking { runManualSequence(host, 150_000_000, 3000, 12, timeoutMs = 10_000, stop) }
        assertTrue("not left to time out", System.nanoTime() - started < 5_000_000_000L)
        assertTrue(host.finished)
    }

    @Test
    fun `a completed sequence takes the frames from its first start`() {
        val host = FakeHost(Ends.Complete)
        run(host)
        assertEquals(1000L, host.takenFrom)
        // Flushed after its last start, so the held-back last image arrives and later ones are dropped.
        assertEquals(1150L, host.flushedAfter)
        assertFalse(host.aborted)
        assertTrue(host.finished)
    }

    @Test
    fun `an aborted sequence gives no frames and empties the ring`() {
        val host = FakeHost(Ends.Abort)
        assertEquals(0, run(host).count)
        assertNull(host.takenFrom)
        assertNull(host.flushedAfter)
        assertTrue(host.aborted)
        assertTrue(host.finished)
    }

    @Test
    fun `a sequence that never ends is aborted after the timeout`() {
        val host = FakeHost(Ends.Never)
        assertEquals(0, run(host).count)
        assertNull(host.takenFrom)
        assertTrue(host.aborted)
        // Frames still in flight (started up to one exposure after the last start) are dropped later.
        assertEquals(1150L + 150_000_000L, host.staleUntil)
        assertTrue(host.finished)
    }

    @Test
    fun `a new session meanwhile gives no frames, the ring holding the other camera's`() {
        val host = FakeHost(Ends.SwitchCamera)
        assertEquals(0, run(host).count)
        assertNull(host.takenFrom)
        assertFalse("the new session's captures are not aborted", host.aborted)
        assertTrue(host.finished)
    }

    @Test
    fun `a disconnect mid-sequence ends it at once with no frames`() {
        val host = FakeHost(Ends.Disconnect)
        val started = System.nanoTime()
        val frames = runBlocking { runManualSequence(host, 150_000_000, 3000, 12, timeoutMs = 10_000) }
        assertEquals(0, frames.count)
        assertTrue("not left to time out", System.nanoTime() - started < 5_000_000_000L)
        assertNull(host.takenFrom)
        assertFalse(host.aborted)
        assertTrue(host.finished)
    }

    @Test
    fun `a sequence that could not start gives no frames and still ends`() {
        val host = FakeHost(Ends.NotStarted)
        assertEquals(0, run(host).count)
        assertNull(host.takenFrom)
        assertTrue(host.finished)
    }

    @Test
    fun `a manual sequence keeps its own frames however long, and drops older ones`() {
        // Two repeating-request frames still in flight (900, 950), then 12 frames 167 ms apart: 1.84 s.
        val sequence = (0 until 12).map { 1_000L + it * 167_000_000L }
        val ts = listOf(900L, 950L) + sequence
        val keep = framesToKeep(ts, ts.map { true }, fromNs = 1_000, maxSpanNs = 1_000_000_000)
        assertEquals((2 until 14).toList(), keep)
    }

    @Test
    fun `the ring keeps frames within the span of the newest, with results when any has one`() {
        val ts = listOf(0L, 1_500_000_000L, 2_000_000_000L, 2_100_000_000L)
        assertEquals(listOf(1, 2, 3), framesToKeep(ts, listOf(true, true, true, true), null, 1_000_000_000))
        assertEquals(listOf(1, 3), framesToKeep(ts, listOf(true, true, false, true), null, 1_000_000_000))
        assertEquals(listOf(1, 2, 3), framesToKeep(ts, listOf(false, false, false, false), null, 1_000_000_000))
    }

    @Test
    fun `the manual request turns AE off, sets exposure, ISO and frame time, and holds white balance and focus`() {
        val set = mutableMapOf<CaptureRequest.Key<*>, Any?>()
        val keys =
            object : RequestKeys {
                override fun <T> set(key: CaptureRequest.Key<T>, value: T) {
                    set[key] = value
                }
            }
        manualExposure(keys, 141_000_000, 2980, focusDistance = 2.5f)
        assertEquals(CameraMetadata.CONTROL_AE_MODE_OFF, set[CaptureRequest.CONTROL_AE_MODE])
        assertEquals(141_000_000L, set[CaptureRequest.SENSOR_EXPOSURE_TIME])
        assertEquals(2980, set[CaptureRequest.SENSOR_SENSITIVITY])
        assertEquals(141_000_000L, set[CaptureRequest.SENSOR_FRAME_DURATION])
        assertEquals(true, set[CaptureRequest.CONTROL_AWB_LOCK])
        assertEquals(CameraMetadata.CONTROL_AF_MODE_OFF, set[CaptureRequest.CONTROL_AF_MODE])
        assertEquals(2.5f, set[CaptureRequest.LENS_FOCUS_DISTANCE])

        set.clear()
        manualExposure(keys, 141_000_000, 2980, focusDistance = null)
        assertFalse("focus left to AF when unknown", CaptureRequest.CONTROL_AF_MODE in set)
        assertFalse(CaptureRequest.LENS_FOCUS_DISTANCE in set)
    }
}
