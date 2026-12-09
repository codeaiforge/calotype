// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.camera

import android.hardware.HardwareBuffer
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.TotalCaptureResult
import android.media.Image

/**
 * RAW frames taken from the ring, oldest first, each with its capture result (null if the result
 * had not arrived), and the camera's static characteristics. The images stay in this slice
 * (FSD rule 5); callers get their size, timestamps and buffers. Close this to release them.
 */
class TakenFrames(private val images: List<Image>, val results: List<TotalCaptureResult?>, val characteristics: CameraCharacteristics?) :
    AutoCloseable {
    val count: Int get() = images.size
    val width: Int get() = images.first().width
    val height: Int get() = images.first().height
    val timestampsNs: List<Long> get() = images.map { it.timestamp }

    /** One HardwareBuffer per frame; the caller closes them. */
    fun hardwareBuffers(): List<HardwareBuffer> = images.map { checkNotNull(it.hardwareBuffer) { "RAW image without a HardwareBuffer" } }

    override fun close() = images.forEach { it.close() }
}
