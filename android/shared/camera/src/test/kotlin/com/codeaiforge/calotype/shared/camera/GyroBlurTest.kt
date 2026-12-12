// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.camera

import kotlin.math.hypot
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #100: the blur integration on synthetic gyro traces. */
class GyroBlurTest {
    /** 200 Hz samples from [fromNs] for [count] samples of angular velocity w(t) (rad/s, t in s). */
    private fun trace(fromNs: Long, count: Int, periodNs: Long = 5_000_000, w: (Double) -> Triple<Double, Double, Double>): GyroSamples {
        val t = LongArray(count) { fromNs + it * periodNs }
        val v = t.map { w(it * 1e-9) }
        return GyroSamples(
            t,
            FloatArray(count) { v[it].first.toFloat() },
            FloatArray(count) { v[it].second.toFloat() },
            FloatArray(count) { v[it].third.toFloat() }
        )
    }

    // Redmi Note 14 5G main camera, roughly: 4080 × 3072 RAW, f ≈ 3200 px.
    private val optics = FrameOptics(focalPx = 3200f, width = 4080, height = 3072)
    private val second = 1_000_000_000L

    @Test
    fun a_steady_phone_predicts_no_blur() {
        val g = trace(0, 400) { Triple(0.0, 0.0, 0.0) }
        val blur = predictedBlurPx(g, FrameExposure(second / 2, 30_000_000, 25_760_000), optics, 0)
        assertEquals(0f, blur!!, 1e-6f)
    }

    /** Constant pitch rate ω over exposure T moves the image f·ω·T pixels, whatever the skew. */
    @Test
    fun constant_pitch_moves_the_image_by_focal_length_times_angle() {
        val w = 0.01 // rad/s, a slow handheld drift
        val g = trace(0, 400) { Triple(w, 0.0, 0.0) }
        val exposureNs = 50_000_000L
        val blur = predictedBlurPx(g, FrameExposure(second / 2, exposureNs, 25_760_000), optics, 0)!!
        assertEquals(3200 * w * 0.05, blur.toDouble(), 1e-3)
        // Yaw the same: the in-plane rate's magnitude counts.
        val yaw = predictedBlurPx(trace(0, 400) { Triple(0.0, -w, 0.0) }, FrameExposure(second / 2, exposureNs, 0), optics, 0)!!
        assertEquals(blur, yaw, 1e-4f)
        val diagonal = predictedBlurPx(
            trace(0, 400) {
                Triple(0.6 * w, 0.8 * w, 0.0)
            },
            FrameExposure(second / 2, exposureNs, 0),
            optics,
            0
        )!!
        assertEquals(blur, diagonal, 1e-3f)
    }

    /** Roll about the optical axis blurs by the mean distance of the grid points from the centre. */
    @Test
    fun roll_blurs_by_distance_from_the_centre() {
        val w = 0.02
        val g = trace(0, 400) { Triple(0.0, 0.0, w) }
        val blur = predictedBlurPx(g, FrameExposure(second / 2, 40_000_000, 0), optics, 0)!!
        val grid = listOf(1.0 / 6, 0.5, 5.0 / 6)
        val meanR = grid.flatMap { u -> grid.map { v -> hypot((u - 0.5) * 4080, (v - 0.5) * 3072) } }.average()
        assertEquals(meanR * w * 0.04, blur.toDouble(), 1e-3)
    }

    /** A shake that only happens late reaches the bottom rows, which the rolling shutter exposes last. */
    @Test
    fun rolling_shutter_skew_shifts_each_row_s_window() {
        val start = second / 2
        val exposureNs = 10_000_000L
        val skewNs = 25_760_000L
        // Still until start + 20 ms, then 0.5 rad/s.
        val g = trace(0, 400) { t -> Triple(if (t * 1e9 >= start + 20_000_000) 0.5 else 0.0, 0.0, 0.0) }
        val withSkew = predictedBlurPx(g, FrameExposure(start, exposureNs, skewNs), optics, 0)!!
        val withoutSkew = predictedBlurPx(g, FrameExposure(start, exposureNs, 0), optics, 0)!!
        assertEquals(0f, withoutSkew, 1e-6f)
        assertTrue("bottom rows see the shake: $withSkew", withSkew > 1f)
    }

    /** A sinusoidal tremor: the path length, not the net displacement, is the blur. */
    @Test
    fun a_tremor_that_reverses_still_blurs() {
        val f = 10.0 // Hz, typical hand tremor
        val amp = 0.05 // rad/s
        val g = trace(0, 400) { t -> Triple(amp * sin(2 * Math.PI * f * t), 0.0, 0.0) }
        // One full period (100 ms) from a zero crossing: net angle 0, path 2·amp/(π f)·... = 4·amp/(2π f).
        val blur = predictedBlurPx(g, FrameExposure(second, 100_000_000, 0), optics, 0)!!
        val expected = 3200 * 4 * amp / (2 * Math.PI * f)
        assertEquals(expected, blur.toDouble(), expected * 0.02)
    }

    /** Gyro time is the camera's minus the offset: a REALTIME camera matches samples directly. */
    @Test
    fun offset_moves_the_window_onto_the_gyro_clock() {
        val offset = 3 * second
        // The shake is in gyro time 0.5–0.6 s; the frame says camera time 3.5 s.
        val g = trace(0, 400) { t -> Triple(if (t in 0.5..0.6) 0.2 else 0.0, 0.0, 0.0) }
        val e = FrameExposure(offset + second / 2, 50_000_000, 0)
        assertEquals(3200 * 0.2 * 0.05, predictedBlurPx(g, e, optics, offset)!!.toDouble(), 0.5)
        assertNull("no samples there", predictedBlurPx(g, e, optics, 0))
    }

    @Test
    fun missing_samples_or_exposure_give_no_prediction() {
        val g = trace(0, 400) { Triple(0.1, 0.0, 0.0) }
        // Past the last sample (2 s).
        assertNull(predictedBlurPx(g, FrameExposure(3 * second, 30_000_000, 0), optics, 0))
        assertNull(predictedBlurPx(g, FrameExposure(second, 0, 0), optics, 0))
        // A 50 ms hole in the trace inside the exposure.
        val t = (0 until 400).map { it * 5_000_000L }.filter { it !in 1_000_000_000L..1_050_000_000L }
        val holed = GyroSamples(t.toLongArray(), FloatArray(t.size) { 0.1f }, FloatArray(t.size), FloatArray(t.size))
        assertNull(predictedBlurPx(holed, FrameExposure(990_000_000, 80_000_000, 0), optics, 0))
        assertNotNull(predictedBlurPx(holed, FrameExposure(1_200_000_000, 30_000_000, 0), optics, 0))
    }

    @Test
    fun realtime_cameras_need_no_offset_and_unknown_ones_are_matched_or_refused() {
        val realtime = 500 * second
        val monotonic = 400 * second // 100 s of deep sleep since boot
        assertEquals(0L, gyroToCameraOffsetNs(TIMESTAMP_SOURCE_REALTIME, 123, realtime, monotonic))
        // UNKNOWN, frame stamped on CLOCK_MONOTONIC 30 ms ago.
        assertEquals(monotonic - realtime, gyroToCameraOffsetNs(TIMESTAMP_SOURCE_UNKNOWN, monotonic - 30_000_000, realtime, monotonic))
        // UNKNOWN but actually realtime.
        assertEquals(0L, gyroToCameraOffsetNs(TIMESTAMP_SOURCE_UNKNOWN, realtime - 30_000_000, realtime, monotonic))
        // UNKNOWN on some other clock.
        assertNull(gyroToCameraOffsetNs(TIMESTAMP_SOURCE_UNKNOWN, 7 * second, realtime, monotonic))
        assertNull(gyroToCameraOffsetNs(null, 7 * second, realtime, monotonic))
    }

    @Test
    fun ring_keeps_the_newest_samples_and_returns_a_window_with_its_neighbours() {
        val ring = GyroRing(capacity = 8)
        (0 until 12).forEach { ring.add(it * 10L, it.toFloat(), 0f, 0f) }
        // Holds 40..110.
        assertEquals(listOf(40L, 50L, 60L, 70L, 80L, 90L, 100L, 110L), ring.between(0, Long.MAX_VALUE).timeNs.toList())
        // 65..85 plus one sample on each side.
        assertEquals(listOf(60L, 70L, 80L, 90L), ring.between(65, 85).timeNs.toList())
        assertEquals(listOf(6f, 7f, 8f, 9f), ring.between(65, 85).x.toList())
        ring.clear()
        assertEquals(0, ring.between(0, Long.MAX_VALUE).size)
    }

    @Test
    fun sampling_period_is_capped_at_200_hz() {
        assertEquals(5_000, Gyroscope.periodUs(500))
        assertEquals(10_000, Gyroscope.periodUs(100))
        assertEquals(5_000, Gyroscope.periodUs(0))
    }
}
