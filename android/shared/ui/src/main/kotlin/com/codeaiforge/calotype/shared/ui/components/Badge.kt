// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeRadius
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType

/** Small label over a photo tile. Figma: Components / Badge (node 2:9). */
@Composable
fun Badge(text: String, modifier: Modifier = Modifier) {
    Box(
        contentAlignment = Alignment.CenterStart,
        modifier =
        modifier
            .height(18.dp)
            .background(CalotypeColor.Scrim80, RoundedCornerShape(CalotypeRadius.R6))
            .padding(horizontal = 6.dp)
    ) {
        Text(text, style = CalotypeType.Text11Regular, color = CalotypeColor.TextPrimary, maxLines = 1)
    }
}

@Preview
@Composable
private fun BadgePreview() = CalotypeTheme { Badge("Night · re-develop") }
