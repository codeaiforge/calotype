// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.widgets.shutterbar.api

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType

/**
 * Shutter bar (Figma: Shutter bar, node 4:81, with Shutter / Main, node 2:54): a 72 dp shutter
 * button inside a 96 dp ring, and a status line under it.
 *
 * ponytail: the ring is drawn in border/strong; its amber steadiness arc needs the gyro-based
 * steadiness estimate, which comes with the capture tuning. The gallery thumbnail and front-camera
 * button arrive with the gallery page and lens switching.
 */
@Composable
fun ShutterBar(enabled: Boolean, status: String?, onShutter: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier =
            Modifier
                .size(96.dp)
                .border(4.dp, CalotypeColor.BorderStrong, CircleShape)
                .semantics {
                    contentDescription = "Take photo"
                    if (!enabled) stateDescription = "Getting frames ready"
                }.clickable(enabled = enabled, role = Role.Button, onClick = onShutter)
        ) {
            Box(
                Modifier
                    .size(72.dp)
                    .background(if (enabled) CalotypeColor.TextPrimary else CalotypeColor.TextTertiary, CircleShape)
            )
        }
        Text(
            status.orEmpty(),
            style = CalotypeType.Text12Regular,
            color = CalotypeColor.TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.height(16.dp)
        )
    }
}

@Preview
@Composable
private fun ShutterBarPreview() = CalotypeTheme { ShutterBar(enabled = true, status = "Saved · 12 frames merged", onShutter = {}) }
