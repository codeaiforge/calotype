// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.manualexposure.api

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.codeaiforge.calotype.shared.camera.CameraController
import com.codeaiforge.calotype.shared.camera.MeteringState
import com.codeaiforge.calotype.shared.camera.PreviewPoint
import com.codeaiforge.calotype.shared.ui.R
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeRadius
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType
import kotlin.math.roundToInt

/** Under the shutter while a focus point is set (Figma screen 30, node 38:161). */
const val FOCUS_HINT = "Tap to focus · hold to lock · slide ☀ to adjust"

/**
 * Screen 30 (Figma node 38:128) over the live preview: tap focuses and meters there, hold also
 * locks AE/AF until the next tap, and sliding ☀ sets exposure compensation. Fill the preview box
 * with it, above the camera surface.
 */
@Composable
fun FocusAndExposure(camera: CameraController, modifier: Modifier = Modifier) {
    val state by camera.metering.collectAsStateWithLifecycle()
    BoxWithConstraints(modifier.fillMaxSize()) {
        val aspect = if (constraints.maxHeight > 0) constraints.maxWidth.toFloat() / constraints.maxHeight else 1f
        FocusExposureOverlay(
            state = state,
            onFocus = { point, lock -> camera.focusAt(point, aspect, lock) },
            onLock = { camera.setLocked(it, aspect) },
            onExposureSteps = camera::setExposureSteps
        )
    }
}

/**
 * The stateless overlay: the focus box at the tapped point, "AE/AF LOCK" above it while locked, and
 * the ☀ exposure slide beside it. TalkBack reaches everything without gestures through custom
 * actions: focus the centre, lock / unlock, exposure up / down.
 */
@Composable
fun FocusExposureOverlay(
    state: MeteringState,
    onFocus: (PreviewPoint, Boolean) -> Unit,
    onLock: (Boolean) -> Unit,
    onExposureSteps: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    val current by rememberUpdatedState(state)
    val focus by rememberUpdatedState(onFocus)
    val actions =
        listOf(
            CustomAccessibilityAction("Focus on the centre") {
                onFocus(PreviewPoint.Centre, false)
                true
            },
            CustomAccessibilityAction(if (state.locked) "Unlock focus and exposure" else "Lock focus and exposure") {
                onLock(!current.locked)
                true
            }
        ) +
            if (state.evMax > state.evMin) {
                listOf(
                    CustomAccessibilityAction("Brighter") {
                        onExposureSteps(current.evSteps + a11ySteps(current))
                        true
                    },
                    CustomAccessibilityAction("Darker") {
                        onExposureSteps(current.evSteps - a11ySteps(current))
                        true
                    }
                )
            } else {
                emptyList()
            }
    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { focus(PreviewPoint(it.x / size.width, it.y / size.height), false) },
                    onLongPress = {
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        focus(PreviewPoint(it.x / size.width, it.y / size.height), true)
                    }
                )
            }.clearAndSetSemantics {
                contentDescription = "Focus and exposure"
                stateDescription = describe(state)
                customActions = actions
            }
    ) {
        val point = state.point ?: return@BoxWithConstraints
        val cx = maxWidth * point.x
        val cy = maxHeight * point.y
        // The slide sits right of the box, or left of it near the right edge.
        val right = cx + TRACK_OFFSET + LABEL_ROOM <= maxWidth
        FocusBox(cx, cy)
        if (state.locked) LockBadge(cx, cy, if (state.canFocus) "AE/AF LOCK" else "AE LOCK")
        if (state.evMax > state.evMin) {
            ExposureSlide(state, cx + if (right) TRACK_OFFSET else -TRACK_OFFSET, cy, right, onExposureSteps)
        }
    }
}

/** Places a [width] × [height] child centred on ([x], [y]) of the parent. */
private fun Modifier.centredAt(x: Dp, y: Dp, width: Dp, height: Dp) = this.offset(x - width / 2, y - height / 2).size(width, height)

/** Focus box (node 38:152): 54 dp, amber 1.5 dp outline. */
@Composable
private fun FocusBox(x: Dp, y: Dp) {
    Box(
        Modifier
            .centredAt(x, y, BOX, BOX)
            .border(1.5.dp, CalotypeColor.AccentDefault, RoundedCornerShape(CalotypeRadius.R8))
    )
}

/** Lock badge (node 38:221): amber pill 10 dp above the box. */
@Composable
private fun LockBadge(x: Dp, y: Dp, label: String) {
    Text(
        label,
        style = CalotypeType.Text12Regular,
        color = CalotypeColor.BgCanvas,
        modifier =
        Modifier
            .layout { measurable, constraints ->
                val p = measurable.measure(constraints)
                layout(p.width, p.height) {
                    p.place(IntOffset((x.toPx() - p.width / 2f).roundToInt(), (y - BOX / 2 - BADGE_GAP).toPx().roundToInt() - p.height))
                }
            }.background(CalotypeColor.AccentDefault, RoundedCornerShape(14.dp))
            .padding(horizontal = 11.5.dp, vertical = 6.5.dp)
    )
}

/**
 * EV track, ☀ and value (nodes 38:223, 38:224, 38:234): a 94 dp track, ☀ moving [DP_PER_EV] per
 * EV from its middle (up = brighter), the value beside it. Dragging anywhere in the 48 dp wide
 * strip around the track sets the compensation in the camera's steps.
 */
@Composable
private fun ExposureSlide(state: MeteringState, x: Dp, y: Dp, labelRight: Boolean, onExposureSteps: (Int) -> Unit) {
    val density = LocalDensity.current
    val current by rememberUpdatedState(state)
    var dragged by remember { mutableFloatStateOf(0f) }
    val drag =
        rememberDraggableState { delta ->
            dragged -= with(density) { delta.toDp().value } / DP_PER_EV.value
            onExposureSteps(current.stepsFor(dragged))
        }
    Box(
        Modifier
            .centredAt(x, y, TOUCH_WIDTH, TRACK_HEIGHT)
            .draggable(drag, Orientation.Vertical, onDragStarted = { dragged = current.ev })
            // A tap on the slide is not a tap to refocus.
            .pointerInput(Unit) { detectTapGestures {} }
    )
    Box(Modifier.centredAt(x, y, 2.dp, TRACK_HEIGHT).alpha(TRACK_ALPHA).background(CalotypeColor.TextPrimary))
    val sunY = y - (DP_PER_EV * state.ev).coerceIn(-TRACK_HEIGHT / 2, TRACK_HEIGHT / 2)
    Icon(
        painterResource(R.drawable.ic_sun),
        contentDescription = null,
        tint = CalotypeColor.AccentDefault,
        modifier = Modifier.centredAt(x, sunY, SUN, SUN)
    )
    Text(
        evText(state.ev),
        style = CalotypeType.Readout12Regular,
        color = CalotypeColor.AccentDefault,
        modifier =
        Modifier.layout { measurable, constraints ->
            val p = measurable.measure(constraints)
            layout(p.width, p.height) {
                val left = if (labelRight) (x + LABEL_GAP).toPx() else (x - LABEL_GAP).toPx() - p.width
                p.place(IntOffset(left.roundToInt(), (sunY.toPx() - p.height / 2f).roundToInt()))
            }
        }
    )
}

/** "+0.7", "−0.3" or "0.0" (Figma node 38:234). */
fun evText(ev: Float): String = if (ev.roundToTenth() == 0f) "0.0" else "%+.1f".format(ev).replace('-', '−')

private fun Float.roundToTenth() = (this * TENTHS).roundToInt() / TENTHS

/** Camera steps in a third of a stop, at least one. */
private fun a11ySteps(state: MeteringState): Int = if (state.evStep <=
    0f
) {
    1
} else {
    (EV_A11Y_STEP / state.evStep).roundToInt().coerceAtLeast(1)
}

private fun describe(state: MeteringState): String {
    val where = if (state.point == null) "Camera chooses focus and exposure" else "Focused where tapped"
    val lock = if (state.locked) ", locked" else ""
    val ev = if (state.evMax > state.evMin) ", exposure ${evText(state.ev)}" else ""
    return where + lock + ev
}

private val BOX = 54.dp
private val BADGE_GAP = 10.dp
private val SUN = 18.dp
private val TRACK_HEIGHT = 94.dp

/** Track centre from the box centre: half the box plus Figma's 14 dp gap, plus half the track. */
private val TRACK_OFFSET = 42.dp

/** Room the value needs past the track before the slide flips to the box's left. */
private val LABEL_ROOM = 48.dp

/** Value's left edge from the track centre (Figma: track at 239 dp, value at 258 dp). */
private val LABEL_GAP = 19.dp
private val TOUCH_WIDTH = 48.dp

/** ☀ travel per EV: ±2 EV fills the track (Figma: +0.7 sits ~18 dp up). */
private val DP_PER_EV = 23.5.dp
private const val TRACK_ALPHA = 0.55f

/** TalkBack's Brighter / Darker change the compensation by a third of a stop. */
private const val EV_A11Y_STEP = 1f / 3
private const val TENTHS = 10f
