// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.switchlens.api

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import com.codeaiforge.calotype.shared.camera.CameraController
import com.codeaiforge.calotype.shared.camera.Facing
import com.codeaiforge.calotype.shared.camera.MAX_CROP_ZOOM
import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToInt

/** A back camera the zoom can use: its id and its zoom relative to the main camera (0.6, 1). */
data class ZoomLens(val id: String, val base: Float)

/** Where a zoom value lands: on [lens], its frame cropped by [crop] (1 = the whole frame). */
data class ZoomStop(val lens: ZoomLens, val crop: Float) {
    val value: Float get() = lens.base * crop
}

/**
 * One zoom value across the back cameras (#71, ADR-0025): 0.6× is the ultra-wide, 1× the main
 * camera, and everything above is a centre crop of the main camera's merged photo, kept at its
 * own pixel count (ADR-0008: nothing is upscaled or invented). The ruler, the lens switcher and
 * the photo's record all name the same value, to a tenth.
 */
object Zoom {
    /** The ruler's ends (Figma screen 31). */
    const val RULER_MIN = 1f
    const val MAX = MAX_CROP_ZOOM

    /**
     * Up to 2× the crop keeps a quarter of the frame or more: 3 MP of the 12 MP RAW, about the
     * pixels of the phone's own screen (2400 × 1080 = 2.6 MP). Past it the photo has fewer pixels
     * than the screen shows, so the ruler turns grey there and the viewfinder says so. (Merging
     * more frames does not add detail past the sensor's 12 MP: #98, measured.)
     */
    const val DETAIL_LIMIT = 2f

    private const val TENTHS = 10

    /**
     * The lens and crop for [value]. Each shorter lens is used up to halfway to the next one; the
     * longest (the main camera) crops, to a tenth, up to [MAX]. Null when there are no lenses.
     */
    fun stop(value: Float, lenses: List<ZoomLens>): ZoomStop? {
        val sorted = lenses.sortedBy { it.base }
        val longest = sorted.lastOrNull() ?: return null
        val lens = sorted.zipWithNext().firstOrNull { (a, b) -> value < (a.base + b.base) / 2 }?.first ?: longest
        val crop = (value / lens.base * TENTHS).roundToInt().toFloat() / TENTHS
        return ZoomStop(lens, if (lens == longest) crop.coerceIn(1f, MAX / lens.base) else 1f)
    }

    /**
     * "2.6×", "2×": the value as the ruler and the lens switcher show it; below 1× rounded down,
     * as camera apps label lenses (0.66 → "0.6×").
     */
    fun label(value: Float): String {
        if (value < 1f) return "%.1f×".format(Locale.ROOT, floor(value * TENTHS) / TENTHS)
        val tenths = (value * TENTHS).roundToInt()
        return if (tenths % TENTHS == 0) "${tenths / TENTHS}×" else "%.1f×".format(Locale.ROOT, tenths / TENTHS.toFloat())
    }

    /** Megapixels a [crop] of a frame of [framePixels] keeps. */
    fun megapixels(framePixels: Long, crop: Float): Float = framePixels / (crop * crop) / PIXELS_PER_MP

    /** "1.8 MP" */
    fun megapixelText(mp: Float): String = "%.1f MP".format(Locale.ROOT, mp)

    private const val PIXELS_PER_MP = 1e6f
}

/**
 * The viewfinder's zoom on a [CameraController]: picks the back camera and sets its crop for a
 * zoom value. Back cameras only; the front camera is never cropped. [activity] counts zoom
 * gestures (pinch, ruler drag), so the screen can show the ruler while one goes on.
 */
class Zoomer(private val camera: CameraController) {
    private val lenses: List<ZoomLens> get() = camera.backChoices.map { ZoomLens(it.id, it.zoom) }

    /** Zoom gestures so far; read it in composition to follow them. */
    var activity by mutableIntStateOf(0)
        private set

    private var gestureValue = 1f

    /** The zoom for this camera and crop: the camera's own zoom × the crop. */
    fun valueOf(cameraId: String?, crop: Float): Float = (lenses.find { it.id == cameraId }?.base ?: 1f) * crop

    /** The zoom now. */
    val value: Float get() = valueOf(camera.selected.value, camera.cropZoom.value)

    /** Zooms to [value]: switches lens when it crosses one (both ways), else crops. */
    fun zoomTo(value: Float, gesture: Boolean = false) {
        if (camera.facing.value != Facing.Back) return
        if (gesture) activity++
        val stop = Zoom.stop(value, lenses)
        if (stop == null) {
            // No lens list (focal length unknown): the camera in use crops.
            camera.setCropZoom(value)
            return
        }
        if (stop.lens.id != camera.selected.value) camera.backChoices.find { it.id == stop.lens.id }?.let(camera::select)
        camera.setCropZoom(stop.crop)
    }

    /** A pinch began: it scales the zoom from here. */
    fun startPinch() {
        gestureValue = value
    }

    /** The pinch spread by [factor] since the last call. */
    fun pinchBy(factor: Float) {
        val min = lenses.minOfOrNull { it.base } ?: 1f
        gestureValue = (gestureValue * factor).coerceIn(min, Zoom.MAX)
        zoomTo(gestureValue, gesture = true)
    }
}

/**
 * Two-finger pinch zooms with [zoomer]. One finger is left alone (taps and drags pass through to
 * other handlers on the same element, such as tap to focus).
 */
fun Modifier.pinchToZoom(zoomer: Zoomer): Modifier = pointerInput(zoomer) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        var pinching = false
        do {
            val event = awaitPointerEvent()
            if (event.changes.count { it.pressed } >= 2) {
                if (!pinching) {
                    pinching = true
                    zoomer.startPinch()
                }
                val factor = event.calculateZoom()
                if (factor != 1f) zoomer.pinchBy(factor)
                event.changes.forEach { if (it.positionChanged()) it.consume() }
            }
        } while (event.changes.any { it.pressed })
    }
}
