// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.calibration.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.shared.ui.R
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeRadius
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType
import com.codeaiforge.calotype.shared.ui.theme.MinTouchTarget

/** Where the on-screen checkerboard is published (docs/board). */
const val BOARD_ADDRESS = "calotype.codeaiforge.com/board"

private const val PERCENT = 100

/** A board corner in the live view, 0..1 on both axes. */
data class Corner(val x: Float, val y: Float)

sealed interface Step {
    val number: Int

    /** 1: get the checkerboard onto a screen or paper. */
    data object Ready : Step {
        override val number = 1
    }

    /** 2 (Figma screen 13): fill the 3 × 3 areas; [board] is the outline in the live view. */
    data class Fill(val shotsPerArea: List<Int>, val board: List<Corner>?) : Step {
        override val number = 2
        val done: Int get() = shotsPerArea.count { it > 0 }
    }

    /** 3: how bent the lines were before and after, as shares of a line's half-length. */
    data class Result(val bendBefore: Float, val bendAfter: Float) : Step {
        override val number = 3

        /** A flat board's lines straighten; if they hardly do, the board was curved (monitor, bent paper). */
        val straightened: Boolean get() = bendAfter < bendBefore / 2
    }
}

/**
 * Ultra-wide calibration, steps 1–3 (Figma screen 13 is step 2; steps 1 and 3 reuse its parts).
 * [preview] is the ultra-wide live view, shown in step 2.
 */
@Composable
fun CalibrationScreen(
    step: Step,
    onCancel: () -> Unit,
    onReady: () -> Unit,
    onShowOnScreen: () -> Unit,
    onPrint: () -> Unit,
    onUse: () -> Unit,
    onTryAgain: () -> Unit,
    preview: @Composable BoxScope.() -> Unit = {}
) {
    Column(Modifier.fillMaxSize().background(CalotypeColor.BgCanvas).statusBarsPadding().navigationBarsPadding()) {
        TopBar(step.number, onCancel)
        when (step) {
            Step.Ready -> ReadyStep(onReady, onShowOnScreen, onPrint)
            is Step.Fill -> {
                Heading(
                    "Fill every area with the checkerboard",
                    "Move the phone so the checkerboard passes through each area. " +
                        "Corners matter most: that is where the lens bends straight lines."
                )
                LiveView(step, preview, Modifier.weight(1f))
                Progress(step)
                BoardOptions(onShowOnScreen, onPrint)
            }
            is Step.Result -> ResultStep(step, onUse, onTryAgain)
        }
    }
}

@Composable
private fun ReadyStep(onReady: () -> Unit, onShowOnScreen: () -> Unit, onPrint: () -> Unit) {
    Heading(
        "Show the checkerboard",
        "Calotype straightens the ultra-wide’s bent edges once it has seen a checkerboard from a few angles. " +
            "Put one on a computer screen or on paper first."
    )
    Spacer(Modifier.height(8.dp))
    BoardOptions(onShowOnScreen, onPrint)
    Box(Modifier.fillMaxWidth().padding(20.dp)) {
        Primary("The checkerboard is ready", onReady)
    }
}

@Composable
private fun ResultStep(step: Step.Result, onUse: () -> Unit, onTryAgain: () -> Unit) {
    if (!step.straightened) {
        Heading(
            "The lines did not straighten",
            "The checkerboard was probably not flat, as on a curved monitor or bent paper. " +
                "Show it on a flat screen or on paper lying flat, then try again."
        )
        Box(Modifier.fillMaxWidth().padding(20.dp)) { Primary("Try again", onTryAgain) }
        return
    }
    Heading(
        "Straight lines, fixed",
        "Near the edges, straight lines were bent by %.1f %% of their length; with the calibration they are within %.2f %%. ".format(
            step.bendBefore * PERCENT,
            step.bendAfter * PERCENT
        ) + "Ultra-wide photos are straightened from now on, so their edges are cropped a little."
    )
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(20.dp)) {
        Secondary("Try again", null, onTryAgain, Modifier.weight(1f))
        Primary("Use calibration", onUse, Modifier.weight(1f))
    }
}

@Composable
private fun TopBar(number: Int, onCancel: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 8.dp)) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.align(
                Alignment.CenterStart
            ).heightIn(min = MinTouchTarget).clickable(role = Role.Button, onClick = onCancel)
        ) {
            Text(
                "Cancel",
                style = CalotypeType.Text14Regular,
                color = CalotypeColor.TextPrimary,
                modifier = Modifier.padding(horizontal = 12.dp)
            )
        }
        Text(
            "Step $number of 3",
            style = CalotypeType.Text13Regular,
            color = CalotypeColor.TextSecondary,
            modifier = Modifier.align(Alignment.Center)
        )
    }
    // Stepper (node 8:103): done and current steps amber.
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)
    ) {
        for (i in 1..3) {
            Box(
                Modifier
                    .weight(1f)
                    .height(4.dp)
                    .background(
                        if (i <=
                            number
                        ) {
                            CalotypeColor.AccentDefault
                        } else {
                            CalotypeColor.BorderStrong
                        },
                        RoundedCornerShape(CalotypeRadius.R2)
                    )
            )
        }
    }
}

@Composable
private fun Heading(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
        Text(title, style = CalotypeType.Readout22Semibold, color = CalotypeColor.TextPrimary, modifier = Modifier.semantics { heading() })
        Text(body, style = CalotypeType.Text13Regular, color = CalotypeColor.TextBody)
    }
}

@Composable
private fun LiveView(step: Step.Fill, preview: @Composable BoxScope.() -> Unit, modifier: Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .background(CalotypeColor.Surface4)
            .semantics { contentDescription = "Ultra-wide live view, ${step.done} of 9 areas done" }
    ) {
        preview()
        // Coverage (node 8:161): dashed 3 × 3 areas, covered ones tinted green; the board outlined.
        Canvas(Modifier.fillMaxSize()) {
            val cell = Size(size.width / 3, size.height / 3)
            val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
            for (i in 0 until 9) {
                val tl = Offset((i % 3) * cell.width, (i / 3) * cell.height)
                if (step.shotsPerArea[i] > 0) drawRect(CalotypeColor.StatusPositive16, tl, cell)
                drawRect(CalotypeColor.White25, tl, cell, style = Stroke(1.dp.toPx(), pathEffect = dash))
            }
            step.board?.let { b ->
                val path =
                    Path().apply {
                        moveTo(b[0].x * size.width, b[0].y * size.height)
                        b.drop(1).forEach { lineTo(it.x * size.width, it.y * size.height) }
                        close()
                    }
                drawPath(path, CalotypeColor.StatusPositive, style = Stroke(2.dp.toPx()))
            }
        }
    }
}

@Composable
private fun Progress(step: Step.Fill) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
        Text(
            buildAnnotatedString {
                withStyle(
                    SpanStyle(
                        color = CalotypeColor.AccentDefault,
                        fontFamily = CalotypeType.Readout14Bold.fontFamily,
                        fontWeight = CalotypeType.Readout14Bold.fontWeight
                    )
                ) {
                    append("${step.done}")
                }
                append(" of 9 areas done")
            },
            style = CalotypeType.Text14Regular,
            color = CalotypeColor.TextPrimary,
            modifier = Modifier.weight(1f)
        )
        Text(
            "${step.shotsPerArea.sum()} shots taken automatically",
            style = CalotypeType.Text12Regular,
            color = CalotypeColor.TextSecondary
        )
    }
}

/** "Show on a screen" / "Print A4" and how to use them (node 25:106). */
@Composable
private fun BoardOptions(onShowOnScreen: () -> Unit, onPrint: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(horizontal = 20.dp).padding(top = 14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Primary("Show on a screen", onShowOnScreen, Modifier.weight(1f), icon = R.drawable.ic_monitor)
            Secondary("Print A4", R.drawable.ic_printer, onPrint, Modifier.weight(1f))
        }
        Text(
            "On a laptop or tablet (13″ or larger), open $BOARD_ADDRESS at full brightness (a flat screen, not a curved monitor). " +
                "No screen? Print it on A4 from your phone, at 100% size, or save the PDF. " +
                "Needed once per phone: it fixes the ultra-wide’s bent edges.",
            style = CalotypeType.Text12Regular,
            color = CalotypeColor.TextSecondary
        )
    }
}
