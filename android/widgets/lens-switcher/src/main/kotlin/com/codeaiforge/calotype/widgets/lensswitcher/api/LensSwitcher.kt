// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.widgets.lensswitcher.api

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeRadius
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType

private const val DIMMED = 0.8f

/**
 * Lens switcher (Figma component 2:80): a 52 dp scrim pill of 60 dp lenses, the selected one amber,
 * each with its 35 mm-equivalent focal length. Only lenses Calotype can take RAW photos with are
 * passed in; hide the switcher when there is just one. Lenses are 48 dp tall (Figma: 44) with 2 dp
 * of pill around them, keeping the 52 dp pill and the 48 dp touch target (fsd-guide rule 7).
 */
@Composable
fun LensSwitcher(options: List<LensOption>, selected: String?, onSelect: (LensOption) -> Unit, modifier: Modifier = Modifier) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier.background(CalotypeColor.Scrim75, RoundedCornerShape(26.dp)).padding(2.dp)
    ) {
        for (option in options) {
            val on = option.key == selected
            val ink = if (on) CalotypeColor.BgCanvas else CalotypeColor.TextPrimary
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier =
                Modifier
                    .width(60.dp)
                    .height(48.dp)
                    .background(
                        if (on) CalotypeColor.AccentDefault else CalotypeColor.BgCanvas.copy(alpha = 0f),
                        RoundedCornerShape(CalotypeRadius.R24)
                    )
                    .selectable(selected = on, role = Role.RadioButton) { onSelect(option) }
                    .semantics { contentDescription = option.spoken }
            ) {
                Text(option.label, style = CalotypeType.Text13Semibold, color = ink)
                Text("${option.equivalentMm}mm", style = CalotypeType.Readout10Regular, color = ink, modifier = Modifier.alpha(DIMMED))
            }
        }
    }
}
