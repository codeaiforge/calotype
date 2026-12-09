// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.shared.ui.R
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme
import com.codeaiforge.calotype.shared.ui.theme.MinTouchTarget

/**
 * Top-left back navigation. Figma: Components / Back button (node 2:6): a 22×22 chevron.
 * Figma draws the button 44×44; it is 48×48 here because every touch target must be at
 * least 48 dp (fsd-guide rule 7). Nothing visible changes: the button has no background.
 */
@Composable
fun BackButton(onClick: () -> Unit, modifier: Modifier = Modifier, contentDescription: String = "Back") {
    IconButton(onClick = onClick, modifier = modifier.size(MinTouchTarget)) {
        Icon(
            painter = painterResource(R.drawable.ic_chevron_left),
            contentDescription = contentDescription,
            tint = CalotypeColor.TextPrimary,
            modifier = Modifier.size(22.dp)
        )
    }
}

@Preview
@Composable
private fun BackButtonPreview() = CalotypeTheme {
    Box { BackButton(onClick = {}) }
}
