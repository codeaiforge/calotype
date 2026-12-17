// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.nativebridge

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.ColorSpaceTransform
import android.util.Pair
import com.codeaiforge.calotype.shared.camera.FaceMetering
import uniffi.calotype_ffi.FrameMeta
import uniffi.calotype_ffi.ShadingMeta

/** 10-bit sensors, when neither the result nor the camera reports a white level. */
private const val DEFAULT_WHITE_LEVEL = 1023

/** Camera2's CFA constant as the core's name for it. */
internal fun cfaName(arrangement: Int?): String = when (arrangement) {
    CameraMetadata.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_RGGB -> "RGGB"
    CameraMetadata.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_GRBG -> "GRBG"
    CameraMetadata.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_GBRG -> "GBRG"
    CameraMetadata.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_BGGR -> "BGGR"
    else -> error("unsupported colour filter arrangement $arrangement")
}

/** Mean (scale, offset) of SENSOR_NOISE_PROFILE's per-plane pairs, the core's single noise model. */
internal fun meanNoise(profile: List<kotlin.Pair<Double, Double>>): List<Float>? =
    if (profile.isEmpty()) null else listOf(profile.map { it.first }.average().toFloat(), profile.map { it.second }.average().toFloat())

private fun ColorSpaceTransform.rowMajor(): List<Float> =
    (0 until 3).flatMap { row -> (0 until 3).map { col -> getElement(col, row).toFloat() } }

/** The colour transform calibrated for D65, as the core expects (XYZ → camera). */
private fun d65Transform(c: CameraCharacteristics): List<Float>? {
    val ill2 = c.get(CameraCharacteristics.SENSOR_REFERENCE_ILLUMINANT2)?.toInt()
    val t2 = c.get(CameraCharacteristics.SENSOR_COLOR_TRANSFORM2)
    return if (ill2 == CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_D65 && t2 != null) {
        t2.rowMajor()
    } else {
        c.get(CameraCharacteristics.SENSOR_COLOR_TRANSFORM1)?.rowMajor()
    }
}

/**
 * Builds the core's metadata for one RAW frame from its capture result and the camera, with the
 * gyroscope's [predictedBlurPx] for it (#100; null when unknown).
 */
internal fun frameMeta(
    width: Int,
    height: Int,
    timestampNs: Long,
    result: TotalCaptureResult?,
    camera: CameraCharacteristics?,
    predictedBlurPx: Float? = null
): FrameMeta {
    checkNotNull(camera) { "camera characteristics missing" }
    val pattern = camera.get(CameraCharacteristics.SENSOR_BLACK_LEVEL_PATTERN)
    val black =
        result?.get(CaptureResult.SENSOR_DYNAMIC_BLACK_LEVEL)?.toList()
            ?: listOf(0 to 0, 1 to 0, 0 to 1, 1 to 1).map { (x, y) -> (pattern?.getOffsetForIndex(x, y) ?: 0).toFloat() }
    val white =
        (
            result?.get(CaptureResult.SENSOR_DYNAMIC_WHITE_LEVEL) ?: camera.get(CameraCharacteristics.SENSOR_INFO_WHITE_LEVEL)
                ?: DEFAULT_WHITE_LEVEL
            )
            .toFloat()
    val neutral = result?.get(CaptureResult.SENSOR_NEUTRAL_COLOR_POINT)?.map { it.toFloat() } ?: listOf(1f, 1f, 1f)
    val noise: Array<Pair<Double, Double>>? = result?.get(CaptureResult.SENSOR_NOISE_PROFILE)
    return FrameMeta(
        width = width.toUInt(),
        height = height.toUInt(),
        cfa = cfaName(camera.get(CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT)),
        black = black,
        white = white,
        exposureNs = (result?.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: 0L).toULong(),
        iso = (result?.get(CaptureResult.SENSOR_SENSITIVITY) ?: 0).toUInt(),
        timestampNs = timestampNs.toULong(),
        colorMatrix = d65Transform(camera) ?: listOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f),
        asShotNeutral = neutral,
        noise = noise?.let { n -> meanNoise(n.map { it.first to it.second }) },
        focusPosition = focusPosition(camera, result),
        oisOn = result?.get(CaptureResult.LENS_OPTICAL_STABILIZATION_MODE)?.let { it == CaptureResult.LENS_OPTICAL_STABILIZATION_MODE_ON },
        exposureCompensationEv = exposureCompensationEv(camera, result),
        meteringPoint = meteringPoint(camera, result),
        faceMeteringEv = (result?.request?.tag as? FaceMetering)?.biasEv,
        predictedBlurPx = predictedBlurPx,
        shading = result?.get(CaptureResult.STATISTICS_LENS_SHADING_CORRECTION_MAP)?.let { map ->
            shadingMeta(map.columnCount, map.rowCount, FloatArray(map.gainFactorCount).also { map.copyGainFactors(it, 0) })
        }
    )
}

/**
 * The lens shading map for the core (#125): Camera2's gains as they come, four per point
 * (R, G even row, G odd row, B), row-major; null when there is none or it is the wrong size.
 */
internal fun shadingMeta(columns: Int, rows: Int, gains: FloatArray): ShadingMeta? =
    if (columns < 1 || rows < 1 || gains.size != columns * rows * 4) {
        null
    } else {
        ShadingMeta(width = columns.toUInt(), height = rows.toUInt(), gains = gains.toList())
    }

/** The exposure compensation the frame was taken with, in EV (its steps × the camera's step). */
private fun exposureCompensationEv(camera: CameraCharacteristics, result: CaptureResult?): Float? {
    val steps = result?.get(CaptureResult.CONTROL_AE_EXPOSURE_COMPENSATION) ?: return null
    val step = camera.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP) ?: return null
    return steps * step.toFloat()
}

/**
 * Where the camera was asked to meter (the tap, or the detected face, #126): the centre of the AF
 * region the request asked for (else the AE region) as (x, y) shares of the active array. Read from the
 * request, not the result, so a camera's own default region is never mistaken for a tap; null when
 * none was set (the camera chose).
 */
private fun meteringPoint(camera: CameraCharacteristics, result: TotalCaptureResult?): List<Float>? {
    val active = camera.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return null
    val request = result?.request ?: return null
    val region =
        (request.get(CaptureRequest.CONTROL_AF_REGIONS) ?: request.get(CaptureRequest.CONTROL_AE_REGIONS))
            ?.firstOrNull { it.meteringWeight > 0 }
            ?.rect ?: return null
    return listOf(region.exactCenterX() / active.width(), region.exactCenterY() / active.height()).map { it.coerceIn(0f, 1f) }
}

/**
 * Where the lens was focused as a share of its range: 0 = infinity, 1 = closest focus. Both values
 * are in the same units whether or not the camera calibrates them; null for a fixed-focus lens.
 */
private fun focusPosition(camera: CameraCharacteristics, result: CaptureResult?): Float? {
    val closest = camera.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE)?.takeIf { it > 0f } ?: return null
    return result?.get(CaptureResult.LENS_FOCUS_DISTANCE)?.let { (it / closest).coerceIn(0f, 1f) }
}
