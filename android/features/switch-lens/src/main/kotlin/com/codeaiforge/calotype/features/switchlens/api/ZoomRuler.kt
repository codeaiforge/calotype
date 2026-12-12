// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.switchlens.api

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.shared.ui.R
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeRadius
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType
import java.util.Locale

// Figma screen 31, "Zoom ruler (while pinching)" (node 38:328): a 340 × 56 dp scrim pill; the
// scale runs from 1× at 30 dp to 5× at 310 dp, 70 dp per 1×, a tick every 0.25×.
private val RULER_WIDTH = 340.dp
private val RULER_HEIGHT = 56.dp
private val START = 30.dp
private val PER_X = 70.dp
private const val TICKS_PER_X = 4
private val TRACK_Y = 40.dp
private val TRACK_HEIGHT = 3.dp
private val MAJOR_TOP = 20.dp
private val MINOR_TOP = 25.dp
private val TICK_BOTTOM = 34.dp
private val THUMB_TOP = 14.dp
private val THUMB_HEIGHT = 30.dp
private val THUMB_WIDTH = 2.dp
private val THUMB_MIN_X = 4.dp
private val TICK_WIDTH = 1.dp
private val LABEL_TOP = 4.dp
private val LABEL_WIDTH = 24.dp

/** TalkBack steps the ruler by 0.5×: 1, 1.5, … 5, all values the ruler shows exactly. */
private const val SPOKEN_STEPS = 7

/**
 * The zoom ruler (Figma screen 31): drag along it, or pinch the preview, to zoom from 1× to 5×.
 * Amber up to [Zoom.DETAIL_LIMIT], grey past it, where the crop has less real detail. TalkBack
 * reads it as an adjustable "Zoom" with its value and how many megapixels the photo keeps, and
 * steps it with swipe up / down. [framePixels] is the RAW frame's pixel count, if known.
 */
@Composable
fun ZoomRuler(value: Float, framePixels: Long?, onValueChange: (Float) -> Unit, modifier: Modifier = Modifier) {
    val current by rememberUpdatedState(value)
    val onChange by rememberUpdatedState(onValueChange)
    var dragged by remember { mutableFloatStateOf(value) }
    Box(
        modifier
            .size(RULER_WIDTH, RULER_HEIGHT)
            .background(CalotypeColor.Scrim75, RoundedCornerShape(28.dp))
            .pointerInput(Unit) {
                val perX = PER_X.toPx()
                detectHorizontalDragGestures(onDragStart = { dragged = current }) { change, dx ->
                    change.consume()
                    dragged = (dragged + dx / perX).coerceIn(0f, Zoom.MAX)
                    onChange(dragged)
                }
            }.clearAndSetSemantics {
                contentDescription = "Zoom"
                stateDescription = spokenZoom(value, framePixels)
                progressBarRangeInfo =
                    ProgressBarRangeInfo(value.coerceIn(Zoom.RULER_MIN, Zoom.MAX), Zoom.RULER_MIN..Zoom.MAX, SPOKEN_STEPS)
                setProgress { target ->
                    onChange(target)
                    true
                }
            }
    ) {
        Canvas(Modifier.fillMaxSize()) { drawScale(value) }
        for (x in 1..Zoom.MAX.toInt()) {
            Text(
                "$x×",
                style = CalotypeType.Readout11Regular,
                color = if (x <= Zoom.DETAIL_LIMIT) CalotypeColor.TextPrimary else CalotypeColor.TextTertiary,
                textAlign = TextAlign.Center,
                modifier = Modifier.offset(x = START + PER_X * (x - 1) - LABEL_WIDTH / 2, y = LABEL_TOP).width(LABEL_WIDTH)
            )
        }
    }
}

/** The track, ticks and value marker (Figma node 38:328), in dp from the pill's left. */
private fun DrawScope.drawScale(value: Float) {
    val start = START.toPx()
    val perX = PER_X.toPx()
    val limitX = start + (Zoom.DETAIL_LIMIT - 1f) * perX
    val endX = start + (Zoom.MAX - 1f) * perX
    val trackY = TRACK_Y.toPx()
    val track = TRACK_HEIGHT.toPx()
    val r = CornerRadius(track / 2)
    drawRoundRect(CalotypeColor.AccentDefault, Offset(start, trackY), Size(limitX - start, track), r)
    drawRoundRect(CalotypeColor.TextTertiary, Offset(limitX, trackY), Size(endX - limitX, track), r)
    val ticks = ((Zoom.MAX - 1f) * TICKS_PER_X).toInt()
    for (i in 0..ticks) {
        val x = start + i * perX / TICKS_PER_X
        val major = i % TICKS_PER_X == 0
        val colour = if (i <= TICKS_PER_X * (Zoom.DETAIL_LIMIT - 1f)) CalotypeColor.TextPrimary else CalotypeColor.TextTertiary
        val top = (if (major) MAJOR_TOP else MINOR_TOP).toPx()
        drawRect(colour, Offset(x - TICK_WIDTH.toPx() / 2, top), Size(TICK_WIDTH.toPx(), TICK_BOTTOM.toPx() - top))
    }
    // The value, white, 2 dp wide; below 1× (the ultra-wide) it rests at the left end.
    val thumbX = (start + (value - 1f) * perX).coerceIn(THUMB_MIN_X.toPx(), endX)
    drawRoundRect(
        CalotypeColor.White,
        Offset(thumbX - THUMB_WIDTH.toPx() / 2, THUMB_TOP.toPx()),
        Size(THUMB_WIDTH.toPx(), THUMB_HEIGHT.toPx()),
        CornerRadius(THUMB_WIDTH.toPx() / 2)
    )
}

/**
 * The note over the preview past [Zoom.DETAIL_LIMIT] (Figma "Zoom honesty note", node 38:354):
 * "2.6× · past 2×: a 1.8 MP crop, less real detail". Read out by TalkBack when it appears.
 */
@Composable
fun ZoomHonestyNote(value: Float, framePixels: Long?, modifier: Modifier = Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier =
        modifier
            .height(28.dp)
            .background(CalotypeColor.Scrim85, RoundedCornerShape(CalotypeRadius.R14))
            .padding(horizontal = 10.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
    ) {
        Icon(
            painterResource(R.drawable.ic_alert),
            contentDescription = null,
            tint = CalotypeColor.StatusWarning,
            modifier = Modifier.size(16.dp).align(Alignment.CenterStart)
        )
        Text(
            honestyText(value, framePixels),
            style = CalotypeType.Text12Regular,
            color = CalotypeColor.StatusWarning,
            modifier = Modifier.padding(horizontal = 24.dp)
        )
    }
}

/** The note's words: what the crop keeps, from the frame's pixel count when known. */
fun honestyText(value: Float, framePixels: Long?): String {
    val limit = Zoom.label(Zoom.DETAIL_LIMIT)
    val crop = framePixels?.let { "a ${Zoom.megapixelText(Zoom.megapixels(it, value))} crop" } ?: "a digital crop"
    return "${Zoom.label(value)} · past $limit: $crop, less real detail"
}

/** What TalkBack says for the ruler's value: "2.6×, 1.8 megapixel crop, past 2×: less real detail". */
private fun spokenZoom(value: Float, framePixels: Long?): String {
    if (value < 1f) return "${Zoom.label(value)}, ultra-wide camera"
    if (value <= 1f) return "1×, whole frame"
    val mp = framePixels?.let { ", %.1f megapixel crop".format(Locale.ROOT, Zoom.megapixels(it, value)) } ?: ", crop"
    val past = if (value > Zoom.DETAIL_LIMIT) ", past ${Zoom.label(Zoom.DETAIL_LIMIT)}: less real detail" else ""
    return Zoom.label(value) + mp + past
}
