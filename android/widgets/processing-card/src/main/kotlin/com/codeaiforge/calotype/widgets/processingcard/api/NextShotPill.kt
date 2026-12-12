// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.widgets.processingcard.api

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType

/** The pill's text while another shot may be taken (Figma node 6:81). */
const val READY_TEXT = "Ready for the next shot"

/** The pill's text while the next shot waits for memory (ADR-0031; Figma node 6:81, waiting variant). */
const val WAITING_TEXT = "Waiting for memory"

/**
 * Status pill (Figma screen 7, node 6:81) at the top while photos develop: green "Ready for the
 * next shot", or amber "Waiting for memory" while the next shot has to wait. Nothing while no
 * photo is [developing] and nothing waits. TalkBack announces the change.
 */
@Composable
fun NextShotPill(developing: Boolean, waits: Boolean, modifier: Modifier = Modifier) {
    if (!developing && !waits) return
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier =
        modifier
            .background(CalotypeColor.Surface2, CircleShape)
            .padding(start = 12.dp, end = 11.dp, top = 6.dp, bottom = 6.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
    ) {
        Box(Modifier.size(6.dp).background(if (waits) CalotypeColor.StatusWarning else CalotypeColor.StatusPositive, CircleShape))
        Text(if (waits) WAITING_TEXT else READY_TEXT, style = CalotypeType.Text12Regular, color = CalotypeColor.TextBody)
    }
}
