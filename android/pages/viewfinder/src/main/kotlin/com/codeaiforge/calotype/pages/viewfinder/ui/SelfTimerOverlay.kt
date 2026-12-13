// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.viewfinder.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.codeaiforge.calotype.entities.camerasession.api.SelfTimer
import com.codeaiforge.calotype.features.capturephoto.api.SelfTimerCapture
import com.codeaiforge.calotype.shared.ui.R
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType

/** Under the shutter while the self-timer counts down (Figma screen 32, node 38:393). */
internal const val CANCEL_CAPTION = "Tap the shutter to cancel"

/**
 * The self-timer over the preview (Figma screen 32): the "Self-timer 3 s" chip 14 dp from the
 * top whenever the timer is on, and the large count in the middle while it runs. Each second is
 * spoken by TalkBack (a live region).
 */
@Composable
internal fun BoxScope.SelfTimerOverlay(label: String, remaining: Int?) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(15.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier =
        Modifier
            .align(Alignment.TopCenter)
            .padding(top = 14.dp)
            .height(28.dp)
            .background(CalotypeColor.Scrim85, RoundedCornerShape(14.dp))
            .padding(start = 10.dp, end = 18.dp)
    ) {
        Icon(
            painterResource(R.drawable.ic_timer),
            contentDescription = null,
            tint = CalotypeColor.TextPrimary,
            modifier = Modifier.size(16.dp)
        )
        Text("Self-timer $label", style = CalotypeType.Text12Regular, color = CalotypeColor.TextPrimary)
    }
    if (remaining != null) {
        Box(
            contentAlignment = Alignment.Center,
            modifier =
            Modifier
                .align(Alignment.Center)
                .size(100.dp)
                .background(CalotypeColor.Scrim75, CircleShape)
                .clearAndSetSemantics {
                    contentDescription = "$remaining"
                    liveRegion = LiveRegionMode.Assertive
                }
        ) {
            Text("$remaining", style = CalotypeType.Readout48Semibold, color = CalotypeColor.TextPrimary)
        }
    }
}

/** The countdown over the preview while a self-timer is chosen (Figma screen 32). */
@Composable
internal fun BoxScope.TimerOverlay(choices: PhotoChoices, timer: SelfTimerCapture) {
    val countdown by timer.remaining.collectAsStateWithLifecycle()
    if (choices.timer != SelfTimer.Off) SelfTimerOverlay(choices.timer.label, countdown)
}
