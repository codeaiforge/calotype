// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeRadius
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType
import com.codeaiforge.calotype.shared.ui.theme.MinTouchTarget
import kotlinx.coroutines.delay

/** How long the snackbar offers Undo (Figma: about 6 s). */
const val UNDO_WINDOW_MS = 6_000L

/**
 * Figma: Components / Snackbar / Undo (node 17:120), for recoverable actions. Announced to
 * TalkBack as a polite live region. [onTimeout] runs when Undo was not tapped in time.
 */
@Composable
fun UndoSnackbar(message: String, onUndo: () -> Unit, onTimeout: () -> Unit, modifier: Modifier = Modifier, action: String = "Undo") {
    val timeout by rememberUpdatedState(onTimeout)
    LaunchedEffect(message) {
        delay(UNDO_WINDOW_MS)
        timeout()
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
        modifier
            .fillMaxWidth()
            .height(MinTouchTarget)
            .background(CalotypeColor.Surface5, RoundedCornerShape(CalotypeRadius.R12))
            .border(1.dp, CalotypeColor.BorderStrong, RoundedCornerShape(CalotypeRadius.R12))
            .padding(start = 16.dp, end = 8.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }
    ) {
        Text(message, style = CalotypeType.Text14Regular, color = CalotypeColor.TextPrimary, modifier = Modifier.weight(1f))
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(width = 72.dp, height = MinTouchTarget).clickable(role = Role.Button, onClick = onUndo)
        ) {
            Text(action, style = CalotypeType.Text14Semibold, color = CalotypeColor.AccentDefault)
        }
    }
}

@Preview
@Composable
private fun UndoSnackbarPreview() = CalotypeTheme {
    UndoSnackbar("Photo moved to trash", onUndo = {}, onTimeout = {}, modifier = Modifier.padding(16.dp))
}
