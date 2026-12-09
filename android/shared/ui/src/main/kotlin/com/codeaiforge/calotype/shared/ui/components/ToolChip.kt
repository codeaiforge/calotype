// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeRadius
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType

/**
 * A toggle chip. Figma: Components / Tool chips (node 2:22): 32 dp tall, radius 16.
 * On = amber outline + 12 % amber fill and amber label; off = default border, secondary label.
 * The touch target grows to 48 dp without changing the visual.
 */
@Composable
fun ToolChip(label: String, selected: Boolean, onSelectedChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(CalotypeRadius.R16)
    Box(
        contentAlignment = Alignment.Center,
        modifier =
        modifier
            // toggleable outside the minimum size, so the tappable node itself is >= 48 dp
            .toggleable(value = selected, role = Role.Checkbox, onValueChange = onSelectedChange)
            .minimumInteractiveComponentSize()
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier =
            Modifier
                .height(32.dp)
                .then(if (selected) Modifier.background(CalotypeColor.AccentTint12, shape) else Modifier)
                .border(1.dp, if (selected) CalotypeColor.AccentDefault else CalotypeColor.BorderDefault, shape)
                .padding(horizontal = 12.dp)
        ) {
            Text(
                label,
                style = CalotypeType.Text12Medium,
                color = if (selected) CalotypeColor.AccentDefault else CalotypeColor.TextSecondary
            )
        }
    }
}

@Preview
@Composable
private fun ToolChipPreview() = CalotypeTheme {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ToolChip("Grid", selected = true, onSelectedChange = {})
        ToolChip("Level", selected = true, onSelectedChange = {})
        ToolChip("Zebra", selected = false, onSelectedChange = {})
        ToolChip("Peaking", selected = false, onSelectedChange = {})
    }
}
