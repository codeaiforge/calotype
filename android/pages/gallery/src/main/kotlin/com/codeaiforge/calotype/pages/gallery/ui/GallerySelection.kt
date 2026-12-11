// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.gallery.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.shared.ui.R
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType
import com.codeaiforge.calotype.shared.ui.theme.MinTouchTarget

/**
 * Selecting photos (Figma screen 26, node 37:159): which tiles are selected and what the bar does.
 * [keptSelected] counts the selected photos that still have kept raw frames.
 */
class GallerySelection(
    val keys: Set<String>,
    val keptSelected: Int,
    val onToggle: (String) -> Unit,
    val onAll: () -> Unit,
    val onClose: () -> Unit,
    val actions: SelectionActions
) {
    val active: Boolean get() = keys.isNotEmpty()
}

/** What the selection bar's buttons do with the selected photos. */
class SelectionActions(val onShare: () -> Unit, val onFreeKept: () -> Unit, val onDelete: () -> Unit)

/** Close, "N selected", Select all (Figma node 37:160). The count is a polite live region. */
@Composable
internal fun SelectionTopBar(s: GallerySelection) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(start = 10.dp, end = 4.dp).height(48.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(MinTouchTarget).clickable(role = Role.Button, onClick = s.onClose).semantics {
                contentDescription =
                    "Stop selecting"
            }
        ) { Icon(painterResource(R.drawable.ic_close), contentDescription = null, tint = Color.Unspecified) }
        Text(
            "${s.keys.size} selected",
            style = CalotypeType.Readout24Semibold,
            color = CalotypeColor.TextPrimary,
            modifier =
            Modifier
                .padding(start = 6.dp)
                .weight(1f)
                .semantics {
                    heading()
                    liveRegion = LiveRegionMode.Polite
                }
        )
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.sizeIn(
                minWidth = MinTouchTarget,
                minHeight = MinTouchTarget
            ).clickable(role = Role.Button, onClick = s.onAll).padding(horizontal = 12.dp)
        ) { Text("Select all", style = CalotypeType.Text14Semibold, color = CalotypeColor.AccentDefault) }
    }
}

/** A selected tile's 3 dp amber outline and check, or the empty ring (Figma nodes 37:222–37:227). */
@Composable
internal fun BoxScope.SelectionMarks(selected: Boolean) {
    if (selected) Box(Modifier.matchParentSize().border(3.dp, CalotypeColor.AccentDefault))
    Box(
        contentAlignment = Alignment.Center,
        modifier =
        Modifier
            .align(Alignment.TopEnd)
            .padding(6.dp)
            .size(24.dp)
            .then(
                if (selected) {
                    Modifier.background(CalotypeColor.AccentDefault, CircleShape)
                } else {
                    Modifier.background(CalotypeColor.Scrim75, CircleShape).border(2.dp, CalotypeColor.White, CircleShape)
                }
            )
    ) { if (selected) Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = Color.Unspecified) }
}

/** Share, Free raw frames, Delete (Figma node 37:246). */
@Composable
internal fun SelectionBar(s: GallerySelection) {
    Column(Modifier.fillMaxWidth().background(CalotypeColor.Surface1).navigationBarsPadding()) {
        HorizontalDivider(color = CalotypeColor.BorderDefault, thickness = 1.dp)
        Row(horizontalArrangement = Arrangement.SpaceEvenly, modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 24.dp)) {
            SelectionAction(R.drawable.ic_share, "Share", CalotypeColor.TextPrimary, enabled = true, s.actions.onShare)
            SelectionAction(
                R.drawable.ic_raw,
                "Free raw frames",
                CalotypeColor.TextPrimary,
                enabled = s.keptSelected > 0,
                s.actions.onFreeKept
            )
            SelectionAction(R.drawable.ic_trash, "Delete", CalotypeColor.DangerText, enabled = true, s.actions.onDelete)
        }
    }
}

@Composable
private fun SelectionAction(@DrawableRes icon: Int, label: String, color: Color, enabled: Boolean, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.width(
            110.dp
        ).height(56.dp).clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(top = 4.dp)
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = if (enabled) Color.Unspecified else CalotypeColor.TextTertiary)
        Text(label, style = CalotypeType.Text12Regular, color = if (enabled) color else CalotypeColor.TextTertiary)
    }
}
