// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.camera

import kotlin.math.abs
import kotlin.math.hypot

/** Camera2's SENSOR_INFO_TIMESTAMP_SOURCE values (CameraMetadata), kept here for plain-JVM tests. */
internal const val TIMESTAMP_SOURCE_UNKNOWN = 0
internal const val TIMESTAMP_SOURCE_REALTIME = 1

/** Frames older than this at the shutter are not expected in the ring (12 frames at 30 fps is 0.4 s). */
private const val MAX_FRAME_AGE_NS = 2_000_000_000L

/** A frame can be timestamped slightly after "now" was read on another thread. */
private const val CLOCK_SLACK_NS = 10_000_000L

/** A longer gap between gyro samples (or before / after a window) means samples were lost. */
internal const val MAX_GYRO_GAP_NS = 20_000_000L

/** Rows and columns of points the blur is averaged over, at 1/6, 1/2 and 5/6 of the frame. */
private val GRID = floatArrayOf(1f / 6, 0.5f, 5f / 6)

private const val NS_PER_S = 1e-9

private const val HALF = 0.5

/**
 * Gyroscope samples, oldest first: time (ns, SensorEvent's elapsedRealtimeNanos base) and angular
 * velocity (rad/s) about the device's x, y and z axes.
 */
class GyroSamples(val timeNs: LongArray, val x: FloatArray, val y: FloatArray, val z: FloatArray) {
    init {
        require(x.size == timeNs.size && y.size == timeNs.size && z.size == timeNs.size) { "one value per axis and sample" }
    }

    val size: Int get() = timeNs.size
}

/** One RAW frame's exposure in the camera's time base: first row's start, exposure time, rolling-shutter skew. */
data class FrameExposure(val startNs: Long, val exposureNs: Long, val skewNs: Long)

/** The frame's geometry: focal length and size in RAW pixels. */
data class FrameOptics(val focalPx: Float, val width: Int, val height: Int)

/**
 * What to add to a gyro timestamp (elapsedRealtimeNanos) to get the camera's: 0 when the camera
 * reports REALTIME. A camera with an UNKNOWN source is tried as CLOCK_MONOTONIC (System.nanoTime,
 * what such cameras use in practice), then as realtime: the newest frame must have started within
 * the last 2 s on that clock. Null when neither fits: then frames and gyro cannot be matched.
 */
internal fun gyroToCameraOffsetNs(source: Int?, newestFrameNs: Long, nowRealtimeNs: Long, nowMonotonicNs: Long): Long? {
    if (source == TIMESTAMP_SOURCE_REALTIME) return 0L
    fun recent(now: Long) = newestFrameNs in (now - MAX_FRAME_AGE_NS)..(now + CLOCK_SLACK_NS)
    return when {
        recent(nowMonotonicNs) -> nowMonotonicNs - nowRealtimeNs
        recent(nowRealtimeNs) -> 0L
        else -> null
    }
}

/**
 * Motion blur the gyroscope predicts for one frame, in RAW pixels: on a 3 × 3 grid of points, the
 * path the image travelled under each point while its row was exposed (rows start [FrameExposure.skewNs]
 * apart from top to bottom), averaged. Rotation about the device's x and y axes moves the image by
 * the focal length × the angle; rotation about z (the optical axis) by the point's distance from
 * the centre × the angle; the two are added (an upper bound, whatever the sensor's orientation).
 * Angular velocity is interpolated linearly between samples. [offsetNs] turns gyro time into the
 * camera's ([gyroToCameraOffsetNs]).
 *
 * Null when the exposure is unknown or the samples do not cover every row's exposure (a gap over
 * [MAX_GYRO_GAP_NS]). OIS, when on, removes part of this motion: the prediction is the shake the
 * lens had to correct, not what is left in the frame.
 */
fun predictedBlurPx(gyro: GyroSamples, exposure: FrameExposure, optics: FrameOptics, offsetNs: Long): Float? {
    if (exposure.exposureNs <= 0 || gyro.size < 2) return null
    var total = 0.0
    for (v in GRID) {
        val rowStart = exposure.startNs + (exposure.skewNs * v).toLong() - offsetNs
        val (translation, roll) = integrate(gyro, rowStart, rowStart + exposure.exposureNs) ?: return null
        for (u in GRID) {
            val r = hypot((u - HALF) * optics.width, (v - HALF) * optics.height)
            total += optics.focalPx * translation + r * roll
        }
    }
    return (total / (GRID.size * GRID.size)).toFloat()
}

/**
 * ∫ |ω_xy| dt and ∫ |ω_z| dt (radians) over [from, to) on gyro time, trapezoids between samples and
 * the window's ends; null if the samples leave a gap longer than [MAX_GYRO_GAP_NS] in it.
 */
private fun integrate(g: GyroSamples, from: Long, to: Long): Pair<Double, Double>? {
    val t = g.timeNs
    // Breakpoints: the window's ends and every sample inside it.
    val inside = t.indices.filter { t[it] in (from + 1) until to }
    val covered =
        t.first() - from <= MAX_GYRO_GAP_NS &&
            to - t.last() <= MAX_GYRO_GAP_NS &&
            inside.zipWithNext().none { (a, b) -> t[b] - t[a] > MAX_GYRO_GAP_NS }
    if (!covered) return null
    val times = listOf(from) + inside.map { t[it] } + listOf(to)
    var translation = 0.0
    var roll = 0.0
    for ((a, b) in times.zipWithNext()) {
        val dt = (b - a) * NS_PER_S
        val (xa, ya, za) = at(g, a)
        val (xb, yb, zb) = at(g, b)
        translation += HALF * dt * (hypot(xa, ya) + hypot(xb, yb))
        roll += HALF * dt * (abs(za) + abs(zb))
    }
    return translation to roll
}

/** Angular velocity at [time], linearly interpolated, held flat beyond the first and last sample. */
private fun at(g: GyroSamples, time: Long): Triple<Double, Double, Double> {
    val t = g.timeNs
    val i = t.indexOfFirst { it >= time }
    if (i <= 0) {
        val k = if (i == 0) 0 else t.size - 1
        return Triple(g.x[k].toDouble(), g.y[k].toDouble(), g.z[k].toDouble())
    }
    val f = (time - t[i - 1]).toDouble() / (t[i] - t[i - 1]).coerceAtLeast(1)
    fun lerp(v: FloatArray) = v[i - 1] + f * (v[i] - v[i - 1])
    return Triple(lerp(g.x), lerp(g.y), lerp(g.z))
}
