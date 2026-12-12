// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.camera

import android.hardware.HardwareBuffer
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.media.Image

/**
 * RAW frames taken from the ring, oldest first, each with its capture result (null if the result
 * had not arrived), and the camera's static characteristics. The images stay in this slice
 * (FSD rule 5); callers get their size, timestamps and buffers. Close this to release them.
 *
 * [takenAtNs] is when they were taken, in the frames' time base (null when the gyroscope's clock
 * and the camera's could not be matched); [blur] computes each frame's gyro-predicted blur.
 */
class TakenFrames(
    private val images: List<Image>,
    val results: List<TotalCaptureResult?>,
    val characteristics: CameraCharacteristics?,
    val takenAtNs: Long? = null,
    blur: () -> List<Float?> = { List(images.size) { null } }
) : AutoCloseable {
    /**
     * Motion blur the gyroscope predicts per frame, in RAW pixels (#100); null entries where it is
     * not known (no gyroscope, samples missing). Worked out on first use, off the shutter's path,
     * when the samples covering the newest frame have surely arrived.
     */
    val predictedBlurPx: List<Float?> by lazy(blur)

    val count: Int get() = images.size
    val width: Int get() = images.first().width
    val height: Int get() = images.first().height
    val timestampsNs: List<Long> get() = images.map { it.timestamp }

    /** Each frame's exposure time and ISO as the camera reports them; null without its result. */
    val exposuresNs: List<Long?> get() = results.map { it?.get(CaptureResult.SENSOR_EXPOSURE_TIME) }
    val isos: List<Int?> get() = results.map { it?.get(CaptureResult.SENSOR_SENSITIVITY) }

    /** One HardwareBuffer per frame; the caller closes them. */
    fun hardwareBuffers(): List<HardwareBuffer> = images.map { checkNotNull(it.hardwareBuffer) { "RAW image without a HardwareBuffer" } }

    override fun close() = images.forEach { it.close() }
}
