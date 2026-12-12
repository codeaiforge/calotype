// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.camera

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.util.Size

/**
 * What a camera gives apps in RAW, read from its characteristics (photo options, Figma screen 33):
 * [raw] is the largest RAW the default (binned) mode delivers, the size Calotype captures;
 * [larger] the largest size the camera admits to anywhere (the maximum-resolution pixel array, or
 * a slow "high resolution" JPEG/YUV size), when larger than [raw]; [largerRawOpen] whether that
 * larger mode delivers RAW to apps at all (an ultra-high-resolution sensor).
 */
data class SensorResolution(val raw: Size, val larger: Size?, val largerRawOpen: Boolean) {
    companion object {
        /** The resolution of camera [cameraId]; null if it has no RAW output or cannot be read. */
        fun of(context: Context, cameraId: String): SensorResolution? = runCatching {
            val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val c = manager.getCameraCharacteristics(cameraId)
            val map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return null
            val raw = map.getOutputSizes(ImageFormat.RAW_SENSOR)?.maxByOrNull(::area) ?: return null
            val maxMap = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION)
            val candidates =
                listOfNotNull(c.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE_MAXIMUM_RESOLUTION)) +
                    listOf(ImageFormat.JPEG, ImageFormat.YUV_420_888).flatMap { map.getHighResolutionOutputSizes(it).orEmpty().toList() }
            val larger = candidates.maxByOrNull(::area)?.takeIf { area(it) > area(raw) }
            val ultra = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
                ?.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR) == true
            val largerRaw = ultra && !maxMap?.getOutputSizes(ImageFormat.RAW_SENSOR).isNullOrEmpty()
            SensorResolution(raw, larger, largerRaw)
        }.getOrNull()

        private fun area(s: Size) = s.width.toLong() * s.height
    }
}
