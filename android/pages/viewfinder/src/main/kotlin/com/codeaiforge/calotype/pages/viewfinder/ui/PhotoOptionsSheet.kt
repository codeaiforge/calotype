// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.viewfinder.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.entities.camerasession.api.PhotoAspect
import com.codeaiforge.calotype.entities.camerasession.api.SelfTimer
import com.codeaiforge.calotype.shared.camera.SensorResolution
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType
import com.codeaiforge.calotype.shared.ui.theme.MinTouchTarget
import kotlin.math.roundToInt

private const val PIXELS_PER_MP = 1e6

/**
 * Screen 33, Photo options (Figma node 38:555): the content of the sheet the viewfinder's
 * settings button opens. Aspect ratio and self-timer apply to the next photo and are kept; the
 * resolution is stated, not offered: what the camera really gives apps in RAW ([resolution]).
 */
@Composable
internal fun PhotoOptionsSheet(
    aspect: PhotoAspect,
    onAspect: (PhotoAspect) -> Unit,
    timer: SelfTimer,
    onTimer: (SelfTimer) -> Unit,
    resolution: SensorResolution?,
    onAllSettings: () -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(bottom = 40.dp)) {
        Text(
            "Photo options",
            style = CalotypeType.Text18Semibold,
            color = CalotypeColor.TextPrimary,
            modifier = Modifier.padding(horizontal = 20.dp).semantics { heading() }
        )
        Label("Aspect ratio", top = 14.dp)
        Choice(PhotoAspect.entries, aspect, PhotoAspect::label, onAspect)
        Label("Self-timer", top = 10.dp)
        Choice(SelfTimer.entries, timer, SelfTimer::label, onTimer)
        Label("Resolution", top = 10.dp)
        val (line, detail) = resolutionText(resolution)
        Column(
            verticalArrangement = Arrangement.spacedBy(3.dp),
            modifier =
            Modifier
                .padding(horizontal = 20.dp)
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .background(CalotypeColor.BgCanvas, RoundedCornerShape(14.dp))
                .border(1.dp, CalotypeColor.BorderDefault, RoundedCornerShape(14.dp))
                .padding(horizontal = 13.dp, vertical = 10.dp)
        ) {
            Text(line, style = CalotypeType.Text14Regular, color = CalotypeColor.TextPrimary)
            Text(detail, style = CalotypeType.Text12Regular, color = CalotypeColor.TextSecondary)
        }
        TextButton(
            onClick = onAllSettings,
            modifier = Modifier.padding(start = 8.dp, top = 8.dp).heightIn(min = MinTouchTarget)
        ) {
            Text("All settings ›", style = CalotypeType.Text14Semibold, color = CalotypeColor.AccentDefault)
        }
    }
}

/**
 * The resolution card's two lines (Figma node 38:571), from the camera's characteristics:
 * "12 MP · binned from the 108 MP sensor" only when the camera admits to the larger mode.
 */
internal fun resolutionText(r: SensorResolution?): Pair<String, String> {
    val larger = r?.larger
    return when {
        r == null -> "Not known for this camera yet" to "Calotype takes the largest RAW the camera gives apps."
        larger == null ->
            "${mp(r.raw.width, r.raw.height)} MP · ${r.raw.width} × ${r.raw.height} RAW" to
                "The largest RAW this camera gives apps; no larger size is offered."
        r.largerRawOpen ->
            "${mp(r.raw.width, r.raw.height)} MP · binned from the ${mp(larger.width, larger.height)} MP sensor" to
                "Calotype does not use the ${mp(larger.width, larger.height)} MP mode yet, so it is not offered."
        else ->
            "${mp(r.raw.width, r.raw.height)} MP · binned from the ${mp(larger.width, larger.height)} MP sensor" to
                "${mp(larger.width, larger.height)} MP is not open to apps on this phone, so it is not offered."
    }
}

private fun mp(width: Int, height: Int): Int = (width.toLong() * height / PIXELS_PER_MP).roundToInt()

@Composable
private fun Label(text: String, top: Dp) {
    Text(
        text,
        style = CalotypeType.Text12Regular,
        color = CalotypeColor.TextSecondary,
        modifier = Modifier.padding(start = 20.dp, top = top, bottom = 2.dp).semantics { heading() }
    )
}

/** A 40 dp segmented track (Figma nodes 38:559, 38:565); each segment is a 48 dp target. */
@Composable
private fun <T> Choice(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Box(Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(MinTouchTarget), contentAlignment = Alignment.Center) {
        Box(
            Modifier.fillMaxWidth().height(40.dp)
                .background(CalotypeColor.BgCanvas, RoundedCornerShape(20.dp))
                .border(1.dp, CalotypeColor.BorderDefault, RoundedCornerShape(20.dp))
        )
        Row(Modifier.fillMaxWidth().fillMaxHeight().padding(horizontal = 2.dp).selectableGroup()) {
            options.forEach { option -> Segment(label(option), option == selected) { onSelect(option) } }
        }
    }
}

@Composable
private fun RowScope.Segment(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.weight(1f).fillMaxHeight().selectable(selected, role = Role.RadioButton, onClick = onClick)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier =
            Modifier.fillMaxWidth().height(34.dp).then(
                if (selected) Modifier.background(CalotypeColor.AccentDefault, RoundedCornerShape(17.dp)) else Modifier
            )
        ) {
            Text(
                label,
                style = if (selected) CalotypeType.Text14Semibold else CalotypeType.Text14Regular,
                color = if (selected) CalotypeColor.BgCanvas else CalotypeColor.TextPrimary
            )
        }
    }
}
