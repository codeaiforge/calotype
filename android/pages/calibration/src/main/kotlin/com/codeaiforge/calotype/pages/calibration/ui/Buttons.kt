// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.calibration.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeRadius
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType
import com.codeaiforge.calotype.shared.ui.theme.MinTouchTarget

/** Amber (primary) and outlined (secondary) 48 dp pills, as on Figma screen 13. */
@Composable
internal fun Primary(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: Int? = null) =
    Pill(label, icon, CalotypeColor.AccentDefault, CalotypeColor.BgCanvas, null, onClick, modifier)

@Composable
internal fun Secondary(label: String, icon: Int?, onClick: () -> Unit, modifier: Modifier = Modifier) =
    Pill(label, icon, Color.Transparent, CalotypeColor.TextPrimary, CalotypeColor.BorderStrong, onClick, modifier)

@Composable
@Suppress("LongParameterList")
private fun Pill(label: String, icon: Int?, fill: Color, ink: Color, border: Color?, onClick: () -> Unit, modifier: Modifier) {
    val shape = RoundedCornerShape(CalotypeRadius.R24)
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
        modifier =
        modifier
            .fillMaxWidth()
            .heightIn(min = MinTouchTarget)
            .background(fill, shape)
            .then(if (border != null) Modifier.border(1.dp, border, shape) else Modifier)
            .clickable(role = Role.Button, onClick = onClick)
    ) {
        icon?.let { Icon(painterResource(it), contentDescription = null, tint = ink, modifier = Modifier.size(18.dp)) }
        Text(label, style = CalotypeType.Text14Semibold, color = ink)
    }
}
