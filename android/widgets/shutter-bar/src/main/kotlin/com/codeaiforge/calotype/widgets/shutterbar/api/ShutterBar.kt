// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.widgets.shutterbar.api

import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeRadius
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType

/**
 * Shutter bar (Figma: Shutter bar, node 4:81, with Shutter / Main, node 2:54): a 72 dp shutter
 * button inside a 96 dp ring, and a status line under it.
 *
 * The ring is drawn in border/strong; the amber steadiness arc (node 2:97) fills it clockwise from
 * the top with [steadiness] (0..1, null = no gyroscope: no arc). TalkBack gets it as a state,
 * "Steady" or "Hold still", never announced as it changes; with animations off the arc jumps.
 *
 * [trailing] fills the slot opposite the photos (Camera flip, node 21:147), 36 dp from the edge.
 *
 * [onOpenPhotos] shows the newest photo's [thumbnail] in the "Open photos" slot (node 4:82);
 * without photos the slot stays empty. While photos develop ([processing], 0..1 of the oldest),
 * the slot is "Open photo being processed" (Figma screen 7, node 6:95): a progress ring and, for
 * more than one, a count badge of [pending] photos.
 *
 * TalkBack says [disabledReason] for a shutter that is not [enabled].
 */
@Composable
fun ShutterBar(
    enabled: Boolean,
    status: String?,
    onShutter: () -> Unit,
    modifier: Modifier = Modifier,
    thumbnail: ImageBitmap? = null,
    onOpenPhotos: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    processing: Float? = null,
    pending: Int = 0,
    disabledReason: String = "Getting frames ready",
    steadiness: Float? = null
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (onOpenPhotos != null) {
                PhotosSlot(thumbnail, onOpenPhotos, processing, pending, Modifier.align(Alignment.CenterStart))
            }
            Shutter(enabled, disabledReason, onShutter, steadiness)
            trailing?.let { Box(Modifier.align(Alignment.CenterEnd).padding(end = 36.dp)) { it() } }
        }
        Text(
            status.orEmpty(),
            style = CalotypeType.Text12Regular,
            color = CalotypeColor.TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.height(16.dp)
        )
    }
}

/** The thumbnail slot; with [processing], the ring and badge of Figma node 6:95. */
@Composable
private fun PhotosSlot(thumbnail: ImageBitmap?, onOpen: () -> Unit, processing: Float?, pending: Int, modifier: Modifier) {
    val side = if (processing == null) 52.dp else 48.dp
    Box(
        contentAlignment = Alignment.Center,
        modifier =
        modifier
            .padding(start = 34.dp)
            .size(56.dp)
            .clickable(role = Role.Button, onClick = onOpen)
            .semantics {
                contentDescription = "Open photos"
                if (processing != null) stateDescription = if (pending > 1) "Processing $pending photos" else "Processing a photo"
            }
    ) {
        Box(
            Modifier
                .size(side)
                .clip(RoundedCornerShape(CalotypeRadius.R12))
                .background(CalotypeColor.BorderDefault)
                .then(
                    if (processing ==
                        null
                    ) {
                        Modifier.border(2.dp, CalotypeColor.BorderStrong, RoundedCornerShape(CalotypeRadius.R12))
                    } else {
                        Modifier
                    }
                )
        ) {
            thumbnail?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        }
        if (processing != null) {
            ProgressRing(processing, Modifier.fillMaxSize())
            if (pending > 1) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.align(
                        Alignment.TopEnd
                    ).offset(x = 6.dp, y = (-6).dp).size(20.dp).background(CalotypeColor.AccentDefault, CircleShape)
                ) { Text("$pending", style = CalotypeType.Text11Semibold, color = CalotypeColor.BgCanvas) }
            }
        }
    }
}

/** Figma "progress ring" (node 6:97): a rounded-square track, amber from the top-left clockwise. */
@Composable
private fun ProgressRing(progress: Float, modifier: Modifier) {
    Canvas(modifier) {
        val inset = RING_INSET.toPx()
        val radius = CalotypeRadius.R14.toPx()
        val path = roundedSquare(Rect(inset, inset, size.width - inset, size.height - inset), radius)
        val stroke = Stroke(RING_WIDTH.toPx(), cap = StrokeCap.Round)
        drawPath(path, CalotypeColor.BorderStrong, style = Stroke(RING_WIDTH.toPx()))
        val measure = PathMeasure().apply { setPath(path, false) }
        val done = Path()
        measure.getSegment(0f, measure.length * progress.coerceIn(0f, 1f), done, true)
        drawPath(done, CalotypeColor.AccentDefault, style = stroke)
    }
}

/** A rounded square path starting at the top-left, after the corner, going clockwise. */
private fun roundedSquare(r: Rect, radius: Float) = Path().apply {
    val d = radius * 2
    moveTo(r.left + radius, r.top)
    lineTo(r.right - radius, r.top)
    arcTo(Rect(r.right - d, r.top, r.right, r.top + d), -QUARTER, QUARTER, false)
    lineTo(r.right, r.bottom - radius)
    arcTo(Rect(r.right - d, r.bottom - d, r.right, r.bottom), 0f, QUARTER, false)
    lineTo(r.left + radius, r.bottom)
    arcTo(Rect(r.left, r.bottom - d, r.left + d, r.bottom), QUARTER, QUARTER, false)
    lineTo(r.left, r.top + radius)
    arcTo(Rect(r.left, r.top, r.left + d, r.top + d), 2 * QUARTER, QUARTER, false)
}

private const val QUARTER = 90f
private val RING_INSET: Dp = 2.dp
private val RING_WIDTH: Dp = 3.dp

@Composable
private fun Shutter(enabled: Boolean, disabledReason: String, onShutter: () -> Unit, steadiness: Float?) {
    Box(
        contentAlignment = Alignment.Center,
        modifier =
        Modifier
            .size(96.dp)
            .border(4.dp, CalotypeColor.BorderStrong, CircleShape)
            .semantics {
                contentDescription = "Take photo"
                if (!enabled) {
                    stateDescription = disabledReason
                } else if (steadiness != null) {
                    stateDescription = steadyState(steadiness)
                }
            }.clickable(enabled = enabled, role = Role.Button, onClick = onShutter)
    ) {
        if (steadiness != null) SteadinessArc(steadiness, Modifier.requiredSize(96.dp))
        Box(
            Modifier
                .size(72.dp)
                .background(if (enabled) CalotypeColor.TextPrimary else CalotypeColor.TextTertiary, CircleShape)
        )
    }
}

@Preview
@Composable
private fun ShutterBarPreview() = CalotypeTheme { ShutterBar(enabled = true, status = "Saved · 12 frames merged", onShutter = {}) }

/** The arc counts as steady (full ring, "Steady") from this fill up. */
internal const val STEADY_AT = 0.9f

/** The ring's state for TalkBack. */
fun steadyState(fill: Float) = if (fill >= STEADY_AT) "Steady" else "Hold still"

/** The arc eases to each new fill over this long (the fill is already a 0.3 s mean of the motion). */
private const val ARC_MS = 150

/** Whether the system's animations are off (Remove animations / animator scale 0). */
@Composable
fun animationsOff(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember(resolver) { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

/** Figma "steadiness ring" (node 2:97): amber, clockwise from the top, over the ring's border. */
@Composable
private fun SteadinessArc(fill: Float, modifier: Modifier) {
    val shown = if (animationsOff()) fill else animateFloatAsState(fill, tween(ARC_MS), label = "steadiness").value
    Canvas(modifier) {
        val stroke = ARC_WIDTH.toPx()
        drawArc(
            CalotypeColor.AccentDefault,
            startAngle = -QUARTER,
            sweepAngle = FULL_TURN * shown.coerceIn(0f, 1f),
            useCenter = false,
            topLeft = Offset(stroke / 2, stroke / 2),
            size = Size(size.width - stroke, size.height - stroke),
            style = Stroke(stroke, cap = StrokeCap.Round)
        )
    }
}

private const val FULL_TURN = 360f
private val ARC_WIDTH: Dp = 4.dp
