// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.assist.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeRadius
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType

/** Assist's 64 dp buttons (Figma 5:195, 5:197, 9:111…): outlined, or amber when [primary]. */
@Composable
internal fun AssistButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = false) {
    val shape = RoundedCornerShape(CalotypeRadius.R16)
    Box(
        contentAlignment = Alignment.Center,
        modifier =
        modifier
            .heightIn(min = 64.dp)
            .then(
                if (primary) {
                    Modifier.background(CalotypeColor.AccentDefault, shape)
                } else {
                    Modifier.background(CalotypeColor.Black, shape).border(2.dp, CalotypeColor.White, shape)
                }
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp)
    ) {
        Text(
            label,
            style = if (primary) CalotypeType.Text17Bold else CalotypeType.Text17Semibold,
            color = if (primary) CalotypeColor.Black else CalotypeColor.White
        )
    }
}

/**
 * The white card (Figma 5:191, 9:105). A polite live region: TalkBack reads it whenever its text
 * changes, so guidance and descriptions are heard without moving focus.
 */
@Composable
internal fun AssistCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .background(CalotypeColor.White, RoundedCornerShape(CalotypeRadius.R16))
            .padding(horizontal = 18.dp, vertical = 16.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
    ) { content() }
}

/** "SURE" / "NOT SURE" above a line of the description (Figma 9:106, 9:108). */
@Composable
internal fun Labelled(label: String, text: String, strong: Boolean) {
    Text(label, style = CalotypeType.Text14Bold, color = CalotypeColor.Neutral600)
    Spacer(Modifier.height(4.dp))
    Text(text, style = if (strong) CalotypeType.Text20BoldBody else CalotypeType.Text17Body, color = CalotypeColor.Black)
}
