// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.viewfinder.ui

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.codeaiforge.calotype.features.switchlens.api.Zoom
import com.codeaiforge.calotype.features.switchlens.api.ZoomHonestyNote
import com.codeaiforge.calotype.features.switchlens.api.ZoomRuler
import com.codeaiforge.calotype.features.switchlens.api.Zoomer
import com.codeaiforge.calotype.shared.camera.CameraController
import com.codeaiforge.calotype.shared.camera.CameraState
import com.codeaiforge.calotype.widgets.lensswitcher.api.LensOption
import com.codeaiforge.calotype.widgets.lensswitcher.api.LensSwitcher
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** How long the ruler stays after the last pinch or drag. */
private const val RULER_LINGER_MS = 2_000L

/** The hint under the shutter while zooming (Figma node 38:268, made honest: every zoom is a crop, #98). */
internal const val ZOOM_HINT = "Pinch or drag the ruler · zoom crops the merged photo"

/**
 * The viewfinder's zoom (#71, Figma screen 31): its [value] (0.6× ultra-wide, 1×–5× main
 * camera, cropped), the [crop] the preview shows, and whether the ruler is up.
 */
@Stable
internal class ViewfinderZoom(
    val value: Float,
    val crop: Float,
    /** Pixels of the RAW frame, for the megapixels a crop keeps; null until RAW streams. */
    val framePixels: Long?,
    /** A pinch or ruler drag went on in the last [RULER_LINGER_MS]. */
    val zooming: Boolean,
    /** TalkBack (touch exploration) is on: the ruler stays up, so it can be found and adjusted. */
    val talkBack: Boolean
)

@Composable
internal fun rememberViewfinderZoom(camera: CameraController, zoomer: Zoomer): ViewfinderZoom {
    val selected by camera.selected.collectAsStateWithLifecycle()
    val crop by camera.cropZoom.collectAsStateWithLifecycle()
    val state by camera.state.collectAsStateWithLifecycle()
    // The zoom belongs to this screen: Assist and calibration see the whole frame.
    DisposableEffect(camera) { onDispose { camera.setCropZoom(1f) } }
    var zooming by remember { mutableStateOf(false) }
    LaunchedEffect(zoomer.activity) {
        if (zoomer.activity > 0) {
            zooming = true
            delay(RULER_LINGER_MS)
            zooming = false
        }
    }
    val frame = (state as? CameraState.Previewing)?.rawSize?.let { it.width.toLong() * it.height }
    return ViewfinderZoom(zoomer.valueOf(selected, crop), crop, frame, zooming, rememberTalkBack())
}

/**
 * Over the bottom of the preview: the lens switcher, or the zoom ruler while zooming (Figma
 * screen 31 puts the ruler where the switcher sits); with TalkBack on, both, ruler on top. The
 * selected lens shows the zoom value, so switcher and ruler always agree; [lenses] are at their own
 * zoom (0.6×, 1×). [onZoom] zooms to a value ([Zoomer.zoomTo]). Past 2× a note at the
 * top of the preview says the crop has less real detail.
 */
@Composable
internal fun BoxScope.ZoomControls(
    zoom: ViewfinderZoom,
    lenses: List<LensOption>,
    selected: String?,
    onZoom: (value: Float, gesture: Boolean) -> Unit
) {
    if (zoom.value > Zoom.DETAIL_LIMIT) {
        // Figma node 38:354: 22 dp from the preview's sides, 14 dp from its top.
        ZoomHonestyNote(
            zoom.value,
            zoom.framePixels,
            Modifier.align(Alignment.TopCenter).padding(top = 14.dp, start = 22.dp, end = 22.dp).fillMaxWidth()
        )
    }
    val showSwitcher = lenses.size > 1
    val showRuler = zoom.zooming || zoom.talkBack || (!showSwitcher && zoom.value > 1f)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 12.dp)
    ) {
        if (showRuler) ZoomRuler(zoom.value, zoom.framePixels, onValueChange = { onZoom(it, true) })
        if (showSwitcher && (!showRuler || zoom.talkBack)) {
            LensSwitcher(
                options = lenses.map { it.zoomed(it.key == selected, zoom.crop) },
                selected = selected,
                // A lens goes to its own zoom: tapping 1× while at 2.6× goes back to 1×.
                onSelect = { o -> lenses.find { it.key == o.key }?.let { onZoom(it.zoom, false) } }
            )
        }
    }
}

/** The selected lens at the current crop: "2.6×" over its cropped focal length. */
private fun LensOption.zoomed(selected: Boolean, crop: Float): LensOption =
    if (selected && crop > 1f) copy(zoom = zoom * crop, equivalentMm = (equivalentMm * crop).roundToInt()) else this

/** Whether TalkBack (touch exploration) is on, following changes. */
@Composable
private fun rememberTalkBack(): Boolean {
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager }
    var on by remember { mutableStateOf(manager.isTouchExplorationEnabled) }
    DisposableEffect(manager) {
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { on = it }
        manager.addTouchExplorationStateChangeListener(listener)
        onDispose { manager.removeTouchExplorationStateChangeListener(listener) }
    }
    return on
}
