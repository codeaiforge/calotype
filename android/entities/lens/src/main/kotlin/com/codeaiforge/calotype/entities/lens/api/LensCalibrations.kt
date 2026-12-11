// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.entities.lens.api

import java.io.File
import org.json.JSONObject

/**
 * A lens's distortion from the in-app calibration (#36): radial, `d = u (1 + k1 r² + k2 r⁴)` in
 * coordinates centred on the frame and divided by its half diagonal (calotype-finish `lens`).
 * [bendBefore] and [bendAfter]: how far the board's lines were from straight without and with it
 * (RMS share of a line's half-length).
 */
data class LensCalibration(val k1: Float, val k2: Float, val bendBefore: Float, val bendAfter: Float, val calibratedAt: Long) {
    /** A flat board's lines straighten; one that hardly did was curved (monitor, bent paper) and is not used. */
    val straightened: Boolean get() = bendAfter < bendBefore / 2
}

/** Calibrations by camera id, in app-private storage (`files/lens/<id>.json`). */
class LensCalibrations(private val root: File) {
    fun get(cameraId: String?): LensCalibration? = cameraId?.let { id ->
        runCatching {
            val j = JSONObject(File(root, "$id.json").readText())
            LensCalibration(
                k1 = j.getDouble("k1").toFloat(),
                k2 = j.getDouble("k2").toFloat(),
                bendBefore = j.getDouble("bend_before").toFloat(),
                bendAfter = j.getDouble("bend_after").toFloat(),
                calibratedAt = j.getLong("calibrated_at")
            )
        }.getOrNull()?.takeIf { it.straightened }
    }

    fun save(cameraId: String, c: LensCalibration) {
        root.mkdirs()
        File(root, "$cameraId.json").writeText(
            JSONObject()
                .put("k1", c.k1.toDouble())
                .put("k2", c.k2.toDouble())
                .put("bend_before", c.bendBefore.toDouble())
                .put("bend_after", c.bendAfter.toDouble())
                .put("calibrated_at", c.calibratedAt)
                .toString()
        )
    }

    fun delete(cameraId: String) = File(root, "$cameraId.json").delete()

    companion object {
        fun of(filesDir: File) = LensCalibrations(File(filesDir, "lens"))
    }
}
