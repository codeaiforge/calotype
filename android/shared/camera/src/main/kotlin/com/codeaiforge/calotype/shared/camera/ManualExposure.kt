// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.camera

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import kotlin.math.hypot

/** Fewer gyroscope samples than this in the window say nothing: 0.1 s of them at 200 Hz (5 ms apart). */
private const val MIN_MOTION_SAMPLES = 20

/**
 * What the camera's auto-exposure chose for the newest frame, and what the sensor allows: the
 * inputs of the frames' exposure rule (#97, ADR-0035). [frameDurationNs] is the preview's frame
 * time, the longest frame the zero-shutter-lag ring can hold (null when the result lacks it: the
 * rule then treats the scene as not dim); [focalPx] the focal length in RAW
 * pixels; [manual] whether the camera takes a manual exposure (MANUAL_SENSOR).
 */
data class ExposureNow(
    val exposureNs: Long,
    val iso: Int,
    val frameDurationNs: Long?,
    val oisOn: Boolean,
    val focalPx: Float,
    val isoMin: Int,
    val exposureMaxNs: Long,
    val manual: Boolean
)

/** [ExposureNow] from a capture result; null when it lacks the exposure, ISO or focal length. */
internal fun exposureNow(c: CameraCharacteristics, r: CaptureResult): ExposureNow? {
    val exposure = r.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: return null
    val iso = r.get(CaptureResult.SENSOR_SENSITIVITY) ?: return null
    val focal = focalPx(c, r) ?: return null
    val caps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: intArrayOf()
    return ExposureNow(
        exposureNs = exposure,
        iso = iso,
        frameDurationNs = r.get(CaptureResult.SENSOR_FRAME_DURATION),
        oisOn = r.get(CaptureResult.LENS_OPTICAL_STABILIZATION_MODE) == CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON,
        focalPx = focal,
        isoMin = c.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)?.lower ?: iso,
        exposureMaxNs = c.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)?.upper ?: exposure,
        manual = CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR in caps
    )
}

/** Sets request keys: a [CaptureRequest.Builder] in the app ([keys]), a map in tests. */
internal interface RequestKeys {
    fun <T> set(key: CaptureRequest.Key<T>, value: T)
}

internal fun CaptureRequest.Builder.keys() = object : RequestKeys {
    override fun <T> set(key: CaptureRequest.Key<T>, value: T) = this@keys.set(key, value)
}

/**
 * A frame of [exposureNs] at [iso], set by hand: AE off, the frame as long as its exposure, white
 * balance held, and focus held at [focusDistance] (the newest frame's) when known (AF and its
 * regions stay as metered otherwise).
 */
internal fun manualExposure(request: RequestKeys, exposureNs: Long, iso: Int, focusDistance: Float?) {
    request.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
    request.set(CaptureRequest.SENSOR_EXPOSURE_TIME, exposureNs)
    request.set(CaptureRequest.SENSOR_SENSITIVITY, iso)
    request.set(CaptureRequest.SENSOR_FRAME_DURATION, exposureNs)
    request.set(CaptureRequest.CONTROL_AWB_LOCK, true)
    focusDistance?.let {
        request.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
        request.set(CaptureRequest.LENS_FOCUS_DISTANCE, it)
    }
}

/**
 * The phone's mean angular speed about the axes across the lens (x and y, what moves the image)
 * from [fromNs] to [toNs], in degrees per second; null with fewer than 20 samples in the window.
 */
fun meanRateDegPerS(g: GyroSamples, fromNs: Long, toNs: Long): Float? {
    val inside = g.timeNs.indices.filter { g.timeNs[it] in fromNs..toNs }
    if (inside.size < MIN_MOTION_SAMPLES) return null
    return Math.toDegrees(inside.map { hypot(g.x[it], g.y[it]).toDouble() }.average()).toFloat()
}

/**
 * True when every sample of the last [holdNs] before [nowNs] turned no faster than [maxDegPerS]
 * across the lens (#76): a mean would hide a jolt. Too few samples (see [meanRateDegPerS]) is not
 * still, nor is a hold that began before [sinceNs] (the press: its shake may not be in the ring yet).
 */
internal fun stillFor(samples: GyroSamples, maxDegPerS: Float, holdNs: Long, nowNs: Long, sinceNs: Long = Long.MIN_VALUE): Boolean {
    if (nowNs - holdNs < sinceNs) return false
    val inside = samples.timeNs.indices.filter { samples.timeNs[it] in (nowNs - holdNs)..nowNs }
    if (inside.size < MIN_MOTION_SAMPLES) return false
    return inside.all { Math.toDegrees(hypot(samples.x[it], samples.y[it]).toDouble()) <= maxDegPerS }
}
