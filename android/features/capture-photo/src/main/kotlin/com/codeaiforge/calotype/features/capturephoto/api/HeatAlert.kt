// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.capturephoto.api

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codeaiforge.calotype.shared.hardware.FULL_FRAMES
import com.codeaiforge.calotype.shared.hardware.framesForThermalStatus
import com.codeaiforge.calotype.shared.hardware.onThermalStatus
import com.codeaiforge.calotype.shared.hardware.thermalStatus
import com.codeaiforge.calotype.shared.ui.R
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeRadius
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType

const val HEAT_TITLE = "Phone is warm"
const val HEAT_BODY = "Photos use fewer frames until it cools. You can keep shooting."

/**
 * Screen 10's heat alert (Figma node 7:99): shown while the phone's thermal status makes a shot
 * use fewer frames than the ring holds (ADR-0039), and gone once it cools. Nothing when cool.
 */
@Composable
fun HeatAlert(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var status by remember { mutableIntStateOf(thermalStatus(context)) }
    DisposableEffect(context) {
        status = thermalStatus(context)
        val stop = onThermalStatus(context) { status = it }
        onDispose { stop() }
    }
    if (framesForThermalStatus(status) < FULL_FRAMES) HeatAlertCard(modifier)
}

/** The alert's card on its own, for screenshots. One TalkBack stop, announced when it appears. */
@Composable
fun HeatAlertCard(modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(CalotypeRadius.R14)
    Row(
        modifier
            .fillMaxWidth()
            .background(CalotypeColor.WarningSurface, shape)
            .border(1.dp, CalotypeColor.WarningBorder, shape)
            .padding(start = 14.dp, end = 16.dp, top = 12.dp, bottom = 14.dp)
            // Announced when it appears; only the title is a heading.
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            painterResource(R.drawable.ic_thermometer),
            contentDescription = null,
            tint = Color.Unspecified,
            modifier = Modifier.padding(top = 1.dp).size(22.dp)
        )
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                HEAT_TITLE,
                style = CalotypeType.Text14Semibold,
                color = CalotypeColor.StatusWarningSubtle,
                modifier = Modifier.semantics { heading() }
            )
            Text(HEAT_BODY, style = CalotypeType.Text12Regular.copy(lineHeight = 16.8.sp), color = CalotypeColor.WarningBody)
        }
    }
}
