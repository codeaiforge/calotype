// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeRadius
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme

/**
 * On/off switch. Figma: Components / Switch / On (node 2:13): 52×32 amber track, 26 dp thumb.
 *
 * ponytail: Figma has no "Switch / Off" yet; off uses surface/6 with a border/strong outline
 * and a secondary-text thumb until the design adds it (tracked in the shared/ui issue).
 */
@Composable
fun CalotypeSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, label: String, modifier: Modifier = Modifier) {
    val thumbX by animateDpAsState(if (checked) 23.dp else 3.dp, label = "thumb")
    Box(
        contentAlignment = Alignment.CenterStart,
        modifier =
        modifier
            // toggleable outside the minimum size, so the tappable node itself is >= 48 dp
            .semantics { contentDescription = label }
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .minimumInteractiveComponentSize()
    ) {
        val track = RoundedCornerShape(CalotypeRadius.R16)
        Box(
            Modifier
                .size(width = 52.dp, height = 32.dp)
                .background(if (checked) CalotypeColor.AccentDefault else CalotypeColor.Surface6, track)
                .then(if (checked) Modifier else Modifier.border(1.dp, CalotypeColor.BorderStrong, track))
        ) {
            Box(
                Modifier
                    .offset(x = thumbX, y = 3.dp)
                    .size(26.dp)
                    .background(if (checked) CalotypeColor.TextPrimary else CalotypeColor.TextSecondary, CircleShape)
            )
        }
    }
}

@Preview
@Composable
private fun SwitchPreview() = CalotypeTheme {
    Row {
        CalotypeSwitch(checked = true, onCheckedChange = {}, label = "On")
        CalotypeSwitch(checked = false, onCheckedChange = {}, label = "Off")
    }
}
