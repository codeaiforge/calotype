// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.camera

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.util.Log
import kotlin.math.hypot

private const val TAG = "CalotypeCamera"

/** Diagonal of a 35 mm frame, for equivalent focal lengths. */
private const val FULL_FRAME_DIAGONAL_MM = 43.27f

/** Camera ids 0..9 are probed for hidden cameras. */
private const val PROBED_IDS = 10

/**
 * What one camera offers, read once from its CameraCharacteristics (shared/hardware's snapshot
 * lists these; ADR-0029).
 */
data class CameraFacts(
    val id: String,
    /** "back", "front" or "external". */
    val facing: String,
    /** INFO_SUPPORTED_HARDWARE_LEVEL: "LEGACY", "LIMITED", "FULL", "LEVEL_3" or "EXTERNAL". */
    val hardwareLevel: String,
    val raw: Boolean,
    val manualSensor: Boolean,
    val yuvReprocessing: Boolean,
    val logical: Boolean,
    /** Optical image stabilisation is offered. */
    val ois: Boolean,
    /** 35 mm-equivalent focal length, from the focal length and the sensor's size. */
    val equivalentMm: Float?
)

/**
 * Every camera id, including physical cameras listed only inside a logical one and cameras hidden
 * from both lists (the Redmi's ultra-wide, id 2, is hidden from `cameraIdList` but opens directly;
 * docs/device-notes). Small ids 0..9 that answer are real cameras.
 */
internal fun allCameraIds(manager: CameraManager): List<String> {
    val listed = manager.cameraIdList.toList()
    val physical = listed.flatMap { manager.getCameraCharacteristics(it).physicalCameraIds }
    val probed = (0 until PROBED_IDS).map(Int::toString).filter { id -> runCatching { manager.getCameraCharacteristics(id) }.isSuccess }
    return (listed + physical + probed).distinct().also { Log.i(TAG, "cameras: listed $listed, physical $physical, probed $probed") }
}

/** The facts of every camera, hidden ones included. Blocking: call off the main thread. */
fun cameraFacts(context: Context): List<CameraFacts> {
    val manager = context.getSystemService(CameraManager::class.java) ?: return emptyList()
    return allCameraIds(manager).mapNotNull { id ->
        runCatching { manager.getCameraCharacteristics(id) }.getOrNull()?.let { cameraFacts(id, it) }
    }
}

/** One camera's facts from its characteristics. */
internal fun cameraFacts(id: String, c: CameraCharacteristics): CameraFacts {
    val caps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)?.toSet().orEmpty()
    return CameraFacts(
        id = id,
        facing =
        when (c.get(CameraCharacteristics.LENS_FACING)) {
            CameraMetadata.LENS_FACING_BACK -> "back"
            CameraMetadata.LENS_FACING_FRONT -> "front"
            else -> "external"
        },
        hardwareLevel =
        when (c.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) {
            CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
            CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
            CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
            CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
            CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
            else -> "unknown"
        },
        raw = CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW in caps,
        manualSensor = CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR in caps,
        yuvReprocessing = CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_YUV_REPROCESSING in caps,
        logical = CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA in caps,
        ois =
        c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)
            ?.contains(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON) == true,
        equivalentMm = equivalentMm(c)
    )
}

/** The camera's 35 mm-equivalent focal length, from its lens and sensor size. */
internal fun equivalentMm(c: CameraCharacteristics): Float? {
    val focal = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()
    val size = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
    return if (focal == null || size == null) null else focal * FULL_FRAME_DIAGONAL_MM / hypot(size.width, size.height)
}

/**
 * The frame's focal length in RAW pixels: the result's LENS_FOCAL_LENGTH (the camera's first one
 * when the result has none) over the sensor's width in mm, times its width in pixels.
 */
internal fun focalPx(c: CameraCharacteristics, result: android.hardware.camera2.CaptureResult): Float? {
    val focal =
        result.get(android.hardware.camera2.CaptureResult.LENS_FOCAL_LENGTH)
            ?: c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()
    val widthMm = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)?.width?.takeIf { it > 0f }
    val widthPx = c.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)?.width
    return if (focal == null || widthMm == null || widthPx == null) null else focal / widthMm * widthPx
}
