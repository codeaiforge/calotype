// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.widgets.processingcard.api

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.features.capturephoto.api.DevelopPhase
import com.codeaiforge.calotype.features.capturephoto.api.DevelopProgress
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeRadius
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType
import java.util.Locale

private const val MS_PER_S = 1000.0

/**
 * Processing card (Figma screen 7, node 6:87): over the bottom of the live view while the oldest
 * photo develops. "Combining N frames", the time so far, a progress bar and the develop's phases,
 * done ones ticked. TalkBack reads it as one progress bar.
 */
@Composable
fun ProcessingCard(progress: DevelopProgress, modifier: Modifier = Modifier) {
    val title = "Combining ${progress.frames} frames"
    val phases = phaseLine(progress.phase)
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier =
        modifier
            .fillMaxWidth()
            .background(CalotypeColor.Scrim85, RoundedCornerShape(CalotypeRadius.R14))
            .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 12.dp)
            .clearAndSetSemantics {
                contentDescription = "$title, ${progress.phase.doing.lowercase(Locale.ROOT)}"
                progressBarRangeInfo = ProgressBarRangeInfo(progress.fraction, 0f..1f)
            }
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(title, style = CalotypeType.Text13Semibold, color = CalotypeColor.TextPrimary, modifier = Modifier.weight(1f))
            Text(
                "%.1f s".format(Locale.ROOT, progress.elapsedMs / MS_PER_S),
                style = CalotypeType.Readout13Regular,
                color = CalotypeColor.TextBody
            )
        }
        Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(CalotypeColor.BorderDefault)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(progress.fraction).background(CalotypeColor.AccentDefault))
        }
        Text(phases, style = CalotypeType.Text12Regular, color = CalotypeColor.TextSecondary)
    }
}

/** "Aligned ✓ · Merging · Colour · Tone": done phases ticked, the current one in progress. */
internal fun phaseLine(current: DevelopPhase) = DevelopPhase.entries.joinToString(" · ") {
    when {
        it < current -> "${it.done} ✓"
        it == current -> it.doing
        else -> it.label
    }
}

@Preview
@Composable
private fun ProcessingCardPreview() = CalotypeTheme {
    ProcessingCard(DevelopProgress(frames = 9, elapsedMs = 800, fraction = 0.6f, phase = DevelopPhase.Merge), Modifier.padding(12.dp))
}
