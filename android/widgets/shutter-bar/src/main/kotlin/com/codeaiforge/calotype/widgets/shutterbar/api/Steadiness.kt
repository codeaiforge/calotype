// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.widgets.shutterbar.api

import android.os.SystemClock
import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import kotlinx.coroutines.delay

/** The ring's state for TalkBack. */
fun steadyText(steady: Boolean) = if (steady) "Steady" else "Hold still"

/**
 * "Steady" as TalkBack hears it, from the arc's fill (#102): the state description changes at
 * 10 Hz otherwise, and each change is read out. Steady from [STEADY_AT]; back to "Hold still"
 * only below [STEADY_OFF]; and a state, once changed, stays for [STEADY_HOLD_MS].
 */
class SteadyLatch(val steady: Boolean, val sinceMs: Long) {
    private fun wanted(fill: Float) = if (steady) fill >= STEADY_OFF else fill >= STEADY_AT

    /** The latch after seeing [fill] at [nowMs]. */
    fun update(fill: Float, nowMs: Long): SteadyLatch =
        if (wanted(fill) == steady || nowMs - sinceMs < STEADY_HOLD_MS) this else SteadyLatch(!steady, nowMs)

    /** How long until [fill], if it stays, may change the state; 0 when it would not. */
    fun waitMs(fill: Float, nowMs: Long): Long = if (wanted(fill) == steady) 0L else (STEADY_HOLD_MS - (nowMs - sinceMs)).coerceAtLeast(0L)

    companion object {
        fun start(fill: Float, nowMs: Long) = SteadyLatch(fill >= STEADY_AT, nowMs - STEADY_HOLD_MS)
    }
}

/** The arc counts as steady (full ring, "Steady") from this fill up. */
const val STEADY_AT = 0.9f

/** ... and stops counting as steady only below this one. */
const val STEADY_OFF = 0.7f

/** A state stays at least this long (ms). */
const val STEADY_HOLD_MS = 1000L

/** The steady state for [fill] with [SteadyLatch]'s hysteresis and hold; null without a fill (no gyroscope). */
@Composable
internal fun rememberSteady(fill: Float?): Boolean? {
    var latch by remember { mutableStateOf(SteadyLatch.start(fill ?: 0f, SystemClock.elapsedRealtime())) }
    LaunchedEffect(fill) {
        val f = fill ?: return@LaunchedEffect
        latch = latch.update(f, SystemClock.elapsedRealtime())
        val wait = latch.waitMs(f, SystemClock.elapsedRealtime())
        if (wait > 0) {
            delay(wait)
            latch = latch.update(f, SystemClock.elapsedRealtime())
        }
    }
    return latch.steady.takeIf { fill != null }
}

/** The arc eases to each new fill over this long (the fill is already a 0.3 s mean of the motion). */
private const val ARC_MS = 150

/** Whether the system's animations are off (Remove animations / animator scale 0). */
@Composable
fun animationsOff(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember(resolver) { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

/** The fill the arc draws: [fill] itself when animations are off, else eased towards it. */
@Composable
fun rememberShownFill(fill: Float): Float =
    if (animationsOff()) fill else animateFloatAsState(fill, tween(ARC_MS), label = "steadiness").value

/** Figma "steadiness ring" (node 2:97): amber, clockwise from the top, over the ring's border. */
@Composable
internal fun SteadinessArc(fill: Float, modifier: Modifier) {
    val shown = rememberShownFill(fill)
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
