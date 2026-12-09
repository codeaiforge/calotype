// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.toggleoverlays.api

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.entities.overlaysettings.api.OverlaySettings
import com.codeaiforge.calotype.shared.ui.components.ToolChip
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme

/**
 * Grid / Level / Zebra / Peaking toggles. Figma: Components / Tool chips (node 2:22), centred,
 * 6 dp apart.
 */
@Composable
fun OverlayToggles(settings: OverlaySettings, onChange: (OverlaySettings) -> Unit, modifier: Modifier = Modifier) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth()
    ) {
        ToolChip("Grid", settings.grid, { onChange(settings.copy(grid = it)) })
        ToolChip("Level", settings.level, { onChange(settings.copy(level = it)) })
        ToolChip("Zebra", settings.zebra, { onChange(settings.copy(zebra = it)) })
        ToolChip("Peaking", settings.peaking, { onChange(settings.copy(peaking = it)) })
    }
}

@Preview
@Composable
private fun OverlayTogglesPreview() = CalotypeTheme { OverlayToggles(OverlaySettings(), {}) }
