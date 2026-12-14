// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.widgets.nightcountdown.api

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.features.capturephoto.api.NightState
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType
import com.codeaiforge.calotype.shared.ui.theme.MinTouchTarget
import com.codeaiforge.calotype.widgets.nightcountdown.ui.announcement
import com.codeaiforge.calotype.widgets.nightcountdown.ui.exposure
import com.codeaiforge.calotype.widgets.nightcountdown.ui.pill
import com.codeaiforge.calotype.widgets.nightcountdown.ui.planOf
import com.codeaiforge.calotype.widgets.nightcountdown.ui.wholeSeconds
import uniffi.calotype_ffi.BurstExposurePlan

private const val MS_PER_S = 1_000L

/** The countdown ring's test tag. */
const val RING_TAG = "night-ring"

/** Ring geometry from Figma 4:149: 196 dp across, a 10 dp amber arc from the top. */
private val RingSize = 196.dp
private val RingStroke = 10.dp
private const val FULL_TURN = 360f
private const val TOP = -90f

/** How much of the ring is filled: the share of the frames' time gone, 0 before they start. */
fun ringFill(state: NightState): Float =
    (state as? NightState.Exposing)?.let { (it.elapsedMs.toFloat() / it.totalMs.coerceAtLeast(1)).coerceIn(0f, 1f) } ?: 0f

/**
 * Night (Figma screen 3, node 4:149) over the preview: the status pill, the countdown ring while
 * the frames are taken, the plan's chips, and Stop exposure while a shot runs. TalkBack hears the
 * start and the end once, never each second; the ring follows the frames without easing.
 */
@Composable
fun NightCountdown(state: NightState, onStop: () -> Unit, modifier: Modifier = Modifier) {
    val running = state == NightState.Settling || state is NightState.Exposing
    // Stacked, not layered: on a short (4:3) preview the ring would sit on the chips.
    Column(modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        pill(state)?.let { Pill(it, announcement(state), Modifier.padding(top = 12.dp)) }
        Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
            if (running) Ring(state)
        }
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth().padding(16.dp)
        ) {
            planOf(state)?.let { Chips(it) }
            Text(
                "Holding the phone by hand? Night takes shorter frames and combines them.",
                style = CalotypeType.Text13Regular,
                color = CalotypeColor.TextSecondary,
                modifier = Modifier.fillMaxWidth()
            )
            if (running) {
                TextButton(
                    onClick = onStop,
                    modifier =
                    Modifier
                        .heightIn(min = MinTouchTarget)
                        .width(172.dp)
                        .border(1.dp, CalotypeColor.BorderStrong, CircleShape)
                ) { Text("Stop exposure", style = CalotypeType.Text16Semibold, color = CalotypeColor.TextPrimary) }
            }
        }
    }
}

/**
 * The pill, which TalkBack hears as [announce] (politely, once per change) while a shot runs:
 * at the settle wait, at the start and at the end; the seconds in between are never read out.
 */
@Composable
private fun Pill(text: String, announce: String?, modifier: Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier =
        modifier
            .background(CalotypeColor.Scrim80, RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .semantics(mergeDescendants = true) {
                announce?.let {
                    liveRegion = LiveRegionMode.Polite
                    contentDescription = it
                }
            }
    ) { Text(text, style = CalotypeType.Text13Medium, color = CalotypeColor.TextPrimary) }
}

@Composable
private fun Ring(state: NightState, modifier: Modifier = Modifier) {
    val fill = ringFill(state)
    val exposing = state as? NightState.Exposing
    // 196 dp, smaller when the space between the pill and the chips is shorter.
    Box(
        contentAlignment = Alignment.Center,
        modifier =
        modifier
            .testTag(RING_TAG)
            .sizeIn(maxWidth = RingSize, maxHeight = RingSize)
            .aspectRatio(1f, matchHeightConstraintsFirst = true)
            .background(CalotypeColor.Scrim80, CircleShape)
    ) {
        Canvas(Modifier.fillMaxSize().padding(RingStroke / 2)) {
            val stroke = Stroke(RingStroke.toPx(), cap = StrokeCap.Round)
            val arc = Size(size.width, size.height)
            drawArc(CalotypeColor.Surface6, 0f, FULL_TURN, false, Offset.Zero, arc, style = stroke)
            if (fill > 0f) drawArc(CalotypeColor.AccentDefault, TOP, FULL_TURN * fill, false, Offset.Zero, arc, style = stroke)
        }
        // Read by TalkBack only on demand: the announcement carries the start and the end.
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clearAndSetSemantics { }) {
            Text("${(exposing?.elapsedMs ?: 0) / MS_PER_S} s", style = CalotypeType.Readout48Semibold, color = CalotypeColor.TextPrimary)
            Spacer(Modifier.height(8.dp))
            exposing?.let {
                Text(
                    "of ${wholeSeconds(it.totalMs)} s · keep still",
                    style = CalotypeType.Text14Regular,
                    color = CalotypeColor.TextSecondary
                )
            }
        }
    }
}

@Composable
private fun Chips(plan: BurstExposurePlan) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        Chip("Exposure", exposure(plan), Modifier.weight(1f))
        Chip("ISO", plan.iso.toString(), Modifier.weight(1f))
        Chip("Frames", plan.frames.toString(), Modifier.weight(1f))
    }
}

@Composable
private fun Chip(label: String, value: String, modifier: Modifier) {
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier =
        modifier
            .background(CalotypeColor.Surface2, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .semantics(mergeDescendants = true) {}
    ) {
        Text(label, style = CalotypeType.Text12Regular, color = CalotypeColor.TextSecondary)
        Text(value, style = CalotypeType.Readout16Regular, color = CalotypeColor.TextPrimary)
    }
}
