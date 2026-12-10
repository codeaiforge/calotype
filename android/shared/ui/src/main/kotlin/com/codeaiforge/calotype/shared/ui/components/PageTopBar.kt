// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType

/** Back button and page title (Figma: Photos / Settings top bar, e.g. node 6:105). */
@Composable
fun PageTopBar(title: String, onBack: () -> Unit, modifier: Modifier = Modifier, style: TextStyle = CalotypeType.Readout24Semibold) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier.statusBarsPadding().padding(start = 10.dp).height(48.dp)) {
        BackButton(onClick = onBack)
        Spacer(Modifier.width(6.dp))
        Text(title, style = style, color = CalotypeColor.TextPrimary, modifier = Modifier.semantics { heading() })
    }
}

@Preview
@Composable
private fun PageTopBarPreview() = CalotypeTheme { PageTopBar("Photos", onBack = {}) }
