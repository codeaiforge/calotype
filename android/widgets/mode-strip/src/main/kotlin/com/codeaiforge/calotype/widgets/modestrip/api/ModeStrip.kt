// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.widgets.modestrip.api

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType
import com.codeaiforge.calotype.shared.ui.theme.MinTouchTarget

/**
 * Mode strip (Figma 2:48): the active mode in amber Semibold. Only modes that exist are listed;
 * Night, Portrait and Pro arrive with their features.
 */
@Composable
fun ModeStrip(modes: List<String>, active: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth().height(48.dp)
    ) {
        for (mode in modes) {
            val on = mode == active
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                Modifier
                    .heightIn(min = MinTouchTarget)
                    .semantics { selected = on }
                    .clickable(role = Role.Tab, enabled = !on) { onSelect(mode) }
                    .padding(horizontal = 10.dp)
            ) {
                Text(
                    mode,
                    style = if (on) CalotypeType.Text14Semibold else CalotypeType.Text14Medium,
                    color = if (on) CalotypeColor.AccentDefault else CalotypeColor.TextSecondary
                )
            }
        }
    }
}
