// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.storage.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codeaiforge.calotype.entities.burst.api.KeepPeriod
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeRadius
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType
import com.codeaiforge.calotype.shared.ui.theme.MinTouchTarget
import kotlin.math.roundToInt

private const val PERCENT = 100

/** "2.1 GB", what it is, and the phone's storage bar with its legend (Figma nodes 37:308–37:314). */
@Composable
internal fun UsageSummary(state: StorageUsage) {
    Text(state.size, style = CalotypeType.Readout48Semibold, color = CalotypeColor.TextPrimary)
    Spacer(Modifier.height(4.dp))
    Text(
        "kept raw frames · ${photosLabel(state.photos)} · ${state.freeOnPhone} free on phone",
        style = CalotypeType.Text13Regular,
        color = CalotypeColor.TextSecondary
    )
    Spacer(Modifier.height(14.dp))
    val other = (state.otherShare * PERCENT).roundToInt()
    val kept = (state.keptShare * PERCENT).roundToInt()
    Column(
        Modifier.clearAndSetSemantics { contentDescription = "Phone storage: other apps $other %, kept raw frames $kept %" },
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(CalotypeColor.BorderDefault)) {
            Share(state.otherShare, CalotypeColor.TextTertiary)
            Share(state.keptShare, CalotypeColor.AccentDefault)
            val rest = 1f - state.otherShare - state.keptShare
            if (rest > 0f) Spacer(Modifier.weight(rest))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("■ Other apps", style = CalotypeType.Text11Regular, color = CalotypeColor.TextSecondary)
            Text("■ Kept raw frames", style = CalotypeType.Text11Regular, color = CalotypeColor.AccentDefault)
        }
    }
}

@Composable
private fun RowScope.Share(share: Float, color: Color) {
    if (share > 0f) Box(Modifier.weight(share).height(8.dp).background(color))
}

/** Uppercase section header, e.g. "LARGEST" (Figma node 37:325). */
@Composable
internal fun SectionHeader(title: String) {
    Text(
        title.uppercase(),
        style = CalotypeType.Text12Semibold.copy(letterSpacing = 0.72.sp),
        color = CalotypeColor.TextSecondary,
        modifier = Modifier.semantics { heading() }
    )
}

/** "Keep raw frames for" 1 day / 7 days / 30 days / Until I delete, and what it means (37:315–37:324). */
@Composable
internal fun PeriodChooser(selected: KeepPeriod, onChoose: (KeepPeriod) -> Unit) {
    SectionHeader("Keep raw frames for")
    Row(Modifier.padding(top = 1.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        KeepPeriod.entries.forEach { p -> PeriodChip(p, p == selected) { if (p != selected) onChoose(p) } }
    }
    Text(
        "Finished photos are never deleted by this. When raw frames go, that photo can no longer be re-developed.",
        style = CalotypeType.Text12Regular.copy(lineHeight = 17.sp),
        color = CalotypeColor.TextSecondary,
        modifier = Modifier.padding(top = 4.dp)
    )
}

/** A 36 dp pill (amber when chosen) inside a 48 dp touch target, read as a radio button. */
@Composable
private fun PeriodChip(period: KeepPeriod, selected: Boolean, onClick: () -> Unit) {
    val shape = CircleShape
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.heightIn(min = MinTouchTarget).selectable(selected, role = Role.RadioButton, onClick = onClick)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier =
            Modifier
                .height(36.dp)
                .then(
                    if (selected) {
                        Modifier.background(CalotypeColor.AccentDefault, shape)
                    } else {
                        Modifier.border(1.dp, CalotypeColor.BorderStrong, shape)
                    }
                ).padding(horizontal = 14.dp)
        ) {
            Text(
                period.label,
                style = CalotypeType.Text13Regular,
                color = if (selected) CalotypeColor.BgCanvas else CalotypeColor.TextPrimary
            )
        }
    }
}

/** One of the largest: thumbnail, when, "15 frames · 180 MB", and Free (Figma node 37:326). */
@Composable
internal fun KeptRowItem(row: KeptRow, onFree: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            .background(CalotypeColor.Surface1, RoundedCornerShape(CalotypeRadius.R12))
            .padding(start = 8.dp, end = 4.dp)
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(CalotypeRadius.R8)).background(CalotypeColor.BorderDefault)) {
            row.thumbnail()?.let {
                Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(row.title, style = CalotypeType.Text13Regular, color = CalotypeColor.TextPrimary)
            Text("${row.frames} frames · ${row.size}", style = CalotypeType.Text12Regular, color = CalotypeColor.TextSecondary)
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier =
            Modifier
                .sizeIn(minWidth = MinTouchTarget, minHeight = MinTouchTarget)
                .clickable(role = Role.Button, onClick = onFree)
                .semantics { contentDescription = "Free raw frames, ${row.title}" }
        ) {
            Text(
                "Free",
                style = CalotypeType.Text13Semibold,
                color = CalotypeColor.AccentDefault,
                modifier = Modifier.padding(horizontal = 12.dp)
            )
        }
    }
}
