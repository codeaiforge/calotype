// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.widgets.portraitblur.api

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType
import com.codeaiforge.calotype.shared.ui.theme.MinTouchTarget
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** The f-number stops, left to right: the further right, the more blur (Figma 38:575). */
val PORTRAIT_F_STOPS: List<Float> = listOf(8f, 5.6f, 4f, 2.8f, 2f, 1.4f)

/** The stop the slider starts on. */
const val PORTRAIT_DEFAULT_F = 2.8f

/** The banner over the preview while Portrait is chosen. */
const val PORTRAIT_BANNER = "Blur is added by the app · listed in the photo record"

/** What the slider reads: "f/2.8 look". */
fun fLook(fNumber: Float): String = "f/${fText(fNumber)} look"

private fun fText(f: Float): String = if (f % 1f == 0f) f.toInt().toString() else String.format(Locale.ROOT, "%.1f", f)

private fun stopIndex(fNumber: Float): Int = PORTRAIT_F_STOPS.indices.minByOrNull { abs(PORTRAIT_F_STOPS[it] - fNumber) } ?: 0

/**
 * The blur slider (Figma 38:575) in a rounded bar: f/8 to f/1.4 in six stops. TalkBack reads it as
 * "Blur, f/2.8 look" and steps it with More blur / Less blur (or swipe up and down).
 */
@Composable
fun PortraitBlurSlider(fNumber: Float, onChange: (Float) -> Unit, modifier: Modifier = Modifier) {
    val index = stopIndex(fNumber)
    val last = PORTRAIT_F_STOPS.lastIndex
    val change by rememberUpdatedState(onChange)
    val current by rememberUpdatedState(index)
    fun step(by: Int): Boolean {
        change(PORTRAIT_F_STOPS[(current + by).coerceIn(0, last)])
        return true
    }
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier =
        modifier
            .fillMaxWidth()
            .background(CalotypeColor.Scrim75, RoundedCornerShape(20.dp))
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clearAndSetSemantics {
                contentDescription = "Blur"
                stateDescription = fLook(fNumber)
                progressBarRangeInfo = ProgressBarRangeInfo(index.toFloat(), 0f..last.toFloat(), last - 1)
                setProgress { target ->
                    change(PORTRAIT_F_STOPS[target.roundToInt().coerceIn(0, last)])
                    true
                }
                customActions =
                    listOf(
                        CustomAccessibilityAction("More blur") { step(1) },
                        CustomAccessibilityAction("Less blur") { step(-1) }
                    )
            }
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text("Blur", style = CalotypeType.Text13Semibold, color = CalotypeColor.TextPrimary, modifier = Modifier.weight(1f))
            Text(fLook(fNumber), style = CalotypeType.Readout13Regular, color = CalotypeColor.AccentDefault)
        }
        Track(index, last) { change(PORTRAIT_F_STOPS[it]) }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("f/8", style = CalotypeType.Readout11Regular, color = CalotypeColor.TextSecondary)
            Text("f/1.4", style = CalotypeType.Readout11Regular, color = CalotypeColor.TextSecondary)
        }
    }
}

/** The stops as dots on a line; tap or drag to the nearest. At least 48 dp tall to hit. */
@Composable
private fun Track(index: Int, last: Int, onStop: (Int) -> Unit) {
    val select by rememberUpdatedState(onStop)
    Box(
        contentAlignment = Alignment.CenterStart,
        modifier =
        Modifier
            .fillMaxWidth()
            .heightIn(min = MinTouchTarget)
            .pointerInput(last) {
                fun at(x: Float) = (x / size.width * last).roundToInt().coerceIn(0, last)
                detectTapGestures { select(at(it.x)) }
            }.pointerInput(last) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    select((change.position.x / size.width * last).roundToInt().coerceIn(0, last))
                }
            }
    ) {
        Box(Modifier.fillMaxWidth().height(3.dp).background(CalotypeColor.TextTertiary, CircleShape))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            for (i in 0..last) {
                val on = i == index
                Box(
                    Modifier
                        .size(if (on) 18.dp else 8.dp)
                        .background(if (on) CalotypeColor.AccentDefault else CalotypeColor.TextSecondary, CircleShape)
                )
            }
        }
    }
}

/**
 * The banner under the overlay chips: the blur is the app's doing, and the photo record lists it.
 * A polite live region, so TalkBack says it once when Portrait is chosen.
 */
@Composable
fun PortraitBanner(modifier: Modifier = Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier =
        modifier
            .background(CalotypeColor.Scrim80, RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
    ) { Text(PORTRAIT_BANNER, style = CalotypeType.Text13Medium, color = CalotypeColor.TextPrimary) }
}
