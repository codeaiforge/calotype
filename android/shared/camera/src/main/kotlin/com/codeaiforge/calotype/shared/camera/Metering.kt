// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.camera

import kotlin.math.abs
import kotlin.math.roundToInt

/** A point on the preview as shares of its width and height, from its top-left corner. */
data class PreviewPoint(val x: Float, val y: Float) {
    companion object {
        val Centre = PreviewPoint(0.5f, 0.5f)
    }
}

/**
 * Tap-to-focus and exposure state applied to every request of the session. [point] is where the
 * photographer tapped (null = the camera chooses, whole-frame metering); [locked] holds AE (and AF,
 * which stays where it settled) until the next tap; [evSteps] is CONTROL_AE_EXPOSURE_COMPENSATION
 * in units of [evStep] EV, within [evMin]..[evMax]. [canFocus] is false for a fixed-focus lens
 * (the tap then only meters).
 */
data class MeteringState(
    val point: PreviewPoint? = null,
    val locked: Boolean = false,
    val evSteps: Int = 0,
    val evStep: Float = 0f,
    val evMin: Int = 0,
    val evMax: Int = 0,
    val canFocus: Boolean = false
) {
    /** The exposure compensation in EV. */
    val ev: Float get() = evSteps * evStep

    /** Steps for [ev] EV, rounded to the camera's step and kept in its range. */
    fun stepsFor(ev: Float): Int = if (evStep <= 0f) 0 else (ev / evStep).roundToInt().coerceIn(evMin, evMax)
}

/**
 * Maps a point on the viewfinder (shares of the view, top-left origin) to shares of the sensor
 * image (active array orientation, top-left origin), undoing what the preview does to the camera
 * image: the GL renderer's centre-crop to fill the view (shared/gl ViewfinderRenderer: [viewAspect]
 * and [contentAspect] are width / height of the view and of the upright camera image), the front
 * camera's horizontal mirror, and the buffer rotation by [sensorOrientation] degrees clockwise.
 */
fun viewToSensor(point: PreviewPoint, viewAspect: Float, contentAspect: Float, sensorOrientation: Int, mirrored: Boolean): PreviewPoint {
    val (sx, sy) = if (viewAspect > contentAspect) 1f to contentAspect / viewAspect else viewAspect / contentAspect to 1f
    val u = (HALF + (point.x - HALF) * sx).let { if (mirrored) 1f - it else it }
    val v = HALF + (point.y - HALF) * sy
    return when (((sensorOrientation % FULL_TURN) + FULL_TURN) % FULL_TURN) {
        QUARTER_TURN -> PreviewPoint(v, 1f - u)
        HALF_TURN -> PreviewPoint(1f - u, 1f - v)
        THREE_QUARTER_TURN -> PreviewPoint(1f - v, u)
        else -> PreviewPoint(u, v)
    }
}

/**
 * The AF / AE region for a point on the sensor image: a square [REGION_SHARE] of the shorter side of
 * what the preview shows, centred on the point and kept inside it. [crop] is the request's crop
 * region (the full active array unless zoom crops it, in active-array coordinates); the preview
 * stream, [previewAspect] = width / height in sensor orientation, is centre-cropped from it.
 */
fun meteringRegion(sensor: PreviewPoint, crop: Region, previewAspect: Float): Region {
    val cropAspect = crop.width.toFloat() / crop.height
    val (w, h) =
        if (cropAspect >
            previewAspect
        ) {
            crop.height * previewAspect to crop.height.toFloat()
        } else {
            crop.width.toFloat() to crop.width / previewAspect
        }
    val left = crop.left + (crop.width - w) / 2f
    val top = crop.top + (crop.height - h) / 2f
    val half = REGION_SHARE * minOf(w, h) / 2f
    val cx = (left + sensor.x.coerceIn(0f, 1f) * w).coerceIn(left + half, left + w - half)
    val cy = (top + sensor.y.coerceIn(0f, 1f) * h).coerceIn(top + half, top + h - half)
    return Region((cx - half).roundToInt(), (cy - half).roundToInt(), (cx + half).roundToInt(), (cy + half).roundToInt())
}

/** A rectangle in active-array pixels (android.graphics.Rect without the framework, for JVM tests). */
data class Region(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

/** The region's side as a share of the preview's shorter side: Figma's 54 dp focus box over 390 dp. */
private const val REGION_SHARE = 0.14f

private const val HALF = 0.5f

private const val QUARTER_TURN = 90
private const val HALF_TURN = 180
private const val THREE_QUARTER_TURN = 270
private const val FULL_TURN = 360

/**
 * The detected face the camera meters on while nobody has tapped (#126, ADR-0051): the largest of
 * the camera's own face rectangles (active-array pixels). The region only moves when the face
 * moved by a quarter of its width or changed size by a quarter, so the repeating request is not
 * re-issued for the detector's jitter; a face missing for [LOST_AFTER] results in a row is let go.
 */
class FaceMeter {
    var region: Region? = null
        private set
    private var misses = 0

    /** Takes one result's faces; true when [region] changed and the request must be re-issued. */
    fun update(faces: List<Region>): Boolean {
        val face = faces.maxByOrNull { it.width.toLong() * it.height }
        misses = if (face == null) misses + 1 else 0
        val next =
            when {
                face == null -> region.takeIf { misses < LOST_AFTER }
                region?.let { differs(it, face) } == false -> region
                else -> face
            }
        val changed = next != region
        region = next
        return changed
    }

    fun reset() {
        region = null
        misses = 0
    }

    private fun differs(a: Region, b: Region): Boolean {
        val shift = maxOf(abs((a.left + a.right) - (b.left + b.right)), abs((a.top + a.bottom) - (b.top + b.bottom))) / 2f
        val ratio = maxOf(a.width, b.width).toFloat() / minOf(a.width, b.width).coerceAtLeast(1)
        return shift > MOVE_SHARE * a.width || ratio > 1f + MOVE_SHARE
    }

    companion object {
        /** About half a second of results at 30 fps. */
        const val LOST_AFTER = 15

        /** A face is "the same" until it moved or resized by this share of its width. */
        private const val MOVE_SHARE = 0.25f

        /**
         * Exposure bias on the face, EV. The camera's AE brings its region to middle grey (about
         * 0.18 linear, 0.46 encoded) whatever the skin; 4/3 EV below lands it near 0.07 linear, 0.3
         * encoded, inside the preferred face brightness of light skin (0.2–0.5) and at the top of
         * dark skin's (0.125–0.3), so dark skin is not pushed bright, and the background keeps
         * 4/3 EV more headroom than metering the face to grey would.
         */
        const val BIAS_EV = -4f / 3f
    }
}

/** The request tag of a frame metered on a detected face: the exposure bias applied, EV (#126). */
data class FaceMetering(val biasEv: Float)
