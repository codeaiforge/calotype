// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.viewfinder.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.entities.overlaysettings.api.OverlaySettings
import com.codeaiforge.calotype.features.toggleoverlays.api.OverlayToggles
import com.codeaiforge.calotype.shared.ui.R
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType
import com.codeaiforge.calotype.shared.ui.theme.MinTouchTarget

/** Figma Viewfinder frame (node 4:2): 390 × 500 dp preview area under the tool chips. */
internal const val PREVIEW_ASPECT = 390f / 500f

/**
 * The viewfinder layout (Figma screen 1). [preview] is the live camera surface; [message] is
 * shown over the preview area when there is no live picture. Exposure readout, frame meter, lens
 * switcher, mode strip and shutter bar join with their features (M6 onwards).
 */
@Composable
internal fun ViewfinderScreen(
    settings: OverlaySettings,
    onSettingsChange: (OverlaySettings) -> Unit,
    message: String?,
    action: Pair<String, () -> Unit>?,
    bottom: @Composable () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    top: @Composable () -> Unit = {},
    banner: @Composable () -> Unit = {},
    above: @Composable () -> Unit = {},
    preview: @Composable BoxScope.() -> Unit
) {
    Column(Modifier.fillMaxSize().background(CalotypeColor.BgCanvas)) {
        // Top bar (node 4:3): [top] in the middle (the status pill of screen 7), settings at the
        // right; flash and the exposure readout arrive with their features.
        Box(Modifier.statusBarsPadding().fillMaxWidth().height(44.dp), contentAlignment = Alignment.CenterEnd) {
            Box(Modifier.align(Alignment.Center)) { top() }
            IconButton(onClick = onOpenSettings, modifier = Modifier.padding(end = 6.dp).size(MinTouchTarget)) {
                Icon(
                    painterResource(R.drawable.ic_sliders),
                    contentDescription = "Settings",
                    tint = CalotypeColor.TextPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        // 32 dp chips centred in 64 dp: 16 dp to the live view, the same as the mode strip's text
        // below it (Figma screen 1, tool chips 4:23).
        OverlayToggles(settings, onSettingsChange, Modifier.height(64.dp))
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxWidth().aspectRatio(PREVIEW_ASPECT).background(CalotypeColor.Surface4)
        ) {
            preview()
            // Under the overlay chips, over the live view's top (Figma 38:575).
            Box(Modifier.align(Alignment.TopCenter)) { banner() }
            if (message != null) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        message,
                        style = CalotypeType.Text13Regular,
                        color = CalotypeColor.TextSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 32.dp)
                    )
                    action?.let { (label, onClick) ->
                        TextButton(onClick = onClick, modifier = Modifier.heightIn(min = MinTouchTarget)) {
                            Text(label, style = CalotypeType.Text14Medium, color = CalotypeColor.AccentDefault)
                        }
                    }
                }
            }
        }
        // Figma screen 1: the mode strip and shutter bar sit right under the live view; extra
        // height on taller phones goes below them, not between.
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
            above()
            bottom()
        }
    }
}
