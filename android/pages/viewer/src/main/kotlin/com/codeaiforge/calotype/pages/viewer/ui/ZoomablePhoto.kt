// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.viewer.ui

import androidx.compose.animation.core.animate
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.util.lerp
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** How far past 100 % (actual pixels) pinching may go. */
private const val MAX_OVER_ACTUAL = 2f
private const val PERCENT = 100f

/**
 * Zoom (1 = fitted) and pan of one photo; [actual] is the zoom at 100 %. The photo scales about
 * the view's centre, so [offset] moves it to keep the point under the fingers (or the tap) still.
 */
internal class ZoomState(val actual: Float, val size: IntSize?, val fit: Float, val view: IntSize) {
    var zoom by mutableFloatStateOf(1f)
    var offset by mutableStateOf(Offset.Zero)

    private val centre get() = Offset(view.width / 2f, view.height / 2f)

    /** Double-tap at [at]: fitted ↔ 100 % on the spot tapped. The zoom and pan to go to. */
    fun toggleTarget(at: Offset): Pair<Float, Offset> {
        if (zoom > 1f) return 1f to Offset.Zero
        val to = actual.coerceAtLeast(1f)
        return to to clamp((at - centre) * (1f - to), to)
    }

    /** A pinch step: scaled by [change] about [centroid] (the fingers, view px), moved by [pan]. */
    fun pinch(change: Float, pan: Offset, centroid: Offset) {
        val to = (zoom * change).coerceIn(1f, (actual * MAX_OVER_ACTUAL).coerceAtLeast(1f))
        val q = centroid - centre
        offset = if (to == 1f) Offset.Zero else clamp(q - (q - offset) * (to / zoom) + pan, to)
        zoom = to
    }

    private fun clamp(o: Offset, z: Float): Offset {
        val mx = (((size?.width ?: 0) * fit * z - view.width) / 2).coerceAtLeast(0f)
        val my = (((size?.height ?: 0) * fit * z - view.height) / 2).coerceAtLeast(0f)
        return Offset(o.x.coerceIn(-mx, mx), o.y.coerceIn(-my, my))
    }
}

/** Double-tap to toggle (eased); pinch always; one-finger pan only when zoomed, so the pager can swipe. */
private fun Modifier.zoomGestures(z: ZoomState, scope: CoroutineScope) = pointerInput(z) {
    detectTapGestures(onDoubleTap = { at ->
        val (toZoom, toOffset) = z.toggleTarget(at)
        val (fromZoom, fromOffset) = z.zoom to z.offset
        // Follows the system's animation scale: with animations removed it lands at once.
        scope.launch {
            animate(0f, 1f) { f, _ ->
                z.zoom = lerp(fromZoom, toZoom, f)
                z.offset = lerp(fromOffset, toOffset, f)
            }
        }
    })
}
    .pointerInput(z) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            do {
                val event = awaitPointerEvent()
                if (event.changes.size > 1 || z.zoom > 1f) {
                    z.pinch(event.calculateZoom(), event.calculatePan(), event.calculateCentroid())
                    event.changes.forEach { c -> if (c.positionChanged()) c.consume() }
                }
            } while (event.changes.any { c -> c.pressed })
        }
    }

/**
 * The photo, fitted to the screen; pinch to zoom, double-tap between fit and 100 % (one photo
 * pixel per screen pixel). [fullSize] is the photo's size in px; [onZoom] reports the zoom in
 * percent of actual pixels, or null when fitted; [onNeedsFull] asks for the full-resolution image
 * once the shown one is too small for the zoom.
 */
@Composable
fun ZoomablePhoto(
    image: ImageBitmap?,
    fullSize: IntSize?,
    description: String,
    onZoom: (Int?) -> Unit,
    onNeedsFull: () -> Unit,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val view = with(LocalDensity.current) { IntSize(maxWidth.roundToPx(), maxHeight.roundToPx()) }
        val size = fullSize ?: image?.let { IntSize(it.width, it.height) }
        // Screen px per photo px when fitted.
        val fit = size?.let { min(view.width.toFloat() / it.width, view.height.toFloat() / it.height) } ?: 1f
        // Keyed on the photo, not the image: the full-resolution image replaces the fitted one
        // while zoomed, and must not reset the zoom.
        val z = remember(size, view) { ZoomState(1f / fit, size, fit, view) }
        val scope = rememberCoroutineScope()
        val percent = (fit * z.zoom * PERCENT).toInt()
        LaunchedEffect(z.zoom > 1f, percent) { onZoom(percent.takeIf { z.zoom > 1f }) }
        LaunchedEffect(z.zoom) { if (image != null && size != null && fit * z.zoom > image.width.toFloat() / size.width) onNeedsFull() }
        image?.let {
            Image(
                it,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier =
                Modifier
                    .fillMaxSize()
                    .semantics {
                        contentDescription = description
                        stateDescription = if (z.zoom > 1f) "Zoomed to $percent percent" else "Fitted to the screen"
                    }.zoomGestures(z, scope)
                    .graphicsLayer {
                        scaleX = z.zoom
                        scaleY = z.zoom
                        translationX = z.offset.x
                        translationY = z.offset.y
                    }
            )
        }
    }
}
