// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.widgets.shutterbar.api

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeRadius
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType

/**
 * Shutter bar (Figma: Shutter bar, node 4:81, with Shutter / Main, node 2:54): a 72 dp shutter
 * button inside a 96 dp ring, and a status line under it.
 *
 * ponytail: the ring is drawn in border/strong; its amber steadiness arc needs the gyro-based
 * steadiness estimate, which comes with the capture tuning.
 *
 * [trailing] fills the slot opposite the photos (Camera flip, node 21:147), 36 dp from the edge.
 *
 * [onOpenPhotos] shows the newest photo's [thumbnail] in the "Open photos" slot (node 4:82);
 * without photos the slot stays empty.
 */
@Composable
fun ShutterBar(
    enabled: Boolean,
    status: String?,
    onShutter: () -> Unit,
    modifier: Modifier = Modifier,
    thumbnail: ImageBitmap? = null,
    onOpenPhotos: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (onOpenPhotos != null) {
                Box(
                    Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 36.dp)
                        .size(52.dp)
                        .clip(RoundedCornerShape(CalotypeRadius.R12))
                        .background(CalotypeColor.BorderDefault)
                        .border(2.dp, CalotypeColor.BorderStrong, RoundedCornerShape(CalotypeRadius.R12))
                        .clickable(role = Role.Button, onClick = onOpenPhotos)
                        .semantics { contentDescription = "Open photos" }
                ) {
                    thumbnail?.let {
                        Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                }
            }
            Shutter(enabled, onShutter)
            trailing?.let { Box(Modifier.align(Alignment.CenterEnd).padding(end = 36.dp)) { it() } }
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

@Composable
private fun Shutter(enabled: Boolean, onShutter: () -> Unit) {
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
}

@Preview
@Composable
private fun ShutterBarPreview() = CalotypeTheme { ShutterBar(enabled = true, status = "Saved · 12 frames merged", onShutter = {}) }
