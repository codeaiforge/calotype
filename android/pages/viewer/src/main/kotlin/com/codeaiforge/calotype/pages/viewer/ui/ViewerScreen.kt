// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.viewer.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.entities.processingrecord.api.RecordSummary
import com.codeaiforge.calotype.shared.ui.R
import com.codeaiforge.calotype.shared.ui.components.BackButton
import com.codeaiforge.calotype.shared.ui.components.UndoSnackbar
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeRadius
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType
import com.codeaiforge.calotype.shared.ui.theme.MinTouchTarget
import com.codeaiforge.calotype.widgets.photorecord.api.PhotoRecordSheet

/** The bars around the photo: what the current page shows. */
data class ViewerBars(
    val title: String,
    val summary: RecordSummary?,
    /** 0-based position among [count] photos. */
    val position: Int,
    val count: Int,
    /** Percent of actual pixels when zoomed in, else null. */
    val zoom: Int?
)

/** What the viewer's buttons do. */
data class ViewerActions(
    val onBack: () -> Unit,
    val onCompare: () -> Unit,
    val onShare: () -> Unit,
    val onDelete: () -> Unit,
    val onUndo: () -> Unit,
    val onTrashSettled: () -> Unit
)

/** "9 frames merged · no detail invented" (Figma node 37:133): the record in one line. */
fun recordLine(s: RecordSummary): String {
    val frames = if (s.framesMerged == 1) "1 frame" else "${s.framesMerged} frames merged"
    return if (s.generative) frames else "$frames · no detail invented"
}

/**
 * Screen 25, Photo viewer (Figma node 37:107): the photo full screen under a top and bottom bar.
 * Edit and Keep RAW arrive with their features (#67, #65); Delete is recoverable, so it gets Undo
 * (screen 19) rather than a dialog. The place line arrives with location (#58).
 */
@Composable
fun ViewerScreen(bars: ViewerBars, actions: ViewerActions, trashed: Boolean, message: String?, photo: @Composable BoxScope.() -> Unit) {
    var recordOpen by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(CalotypeColor.Black)) {
        photo()
        Column(Modifier.align(Alignment.TopCenter).fillMaxWidth()) {
            TopBar(bars.title, actions)
            bars.zoom?.let { ZoomPill(it, Modifier.align(Alignment.CenterHorizontally).padding(top = 16.dp)) }
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            Dots(bars.position, bars.count, Modifier.align(Alignment.CenterHorizontally).padding(bottom = 14.dp))
            message?.let {
                Text(it, style = CalotypeType.Text12Regular, color = CalotypeColor.DangerText, modifier = Modifier.padding(20.dp))
            }
            if (trashed) {
                UndoSnackbar(
                    "Photo moved to trash",
                    onUndo = actions.onUndo,
                    onTimeout = actions.onTrashSettled,
                    modifier = Modifier.padding(16.dp)
                )
            }
            BottomBar(bars.summary, enabled = !trashed, actions, onRecord = { recordOpen = true })
        }
    }
    if (recordOpen && bars.summary != null) RecordSheet(bars.summary) { recordOpen = false }
}

/** Back, the capture time; Before/after (icon/info) and Share (Figma node 37:110). */
@Composable
private fun TopBar(title: String, actions: ViewerActions) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().background(
            CalotypeColor.Scrim80
        ).statusBarsPadding().padding(start = 12.dp, end = 12.dp).height(52.dp)
    ) {
        BackButton(onClick = actions.onBack)
        Spacer(Modifier.width(8.dp))
        Text(
            title,
            style = CalotypeType.Text15Semibold,
            color = CalotypeColor.TextPrimary,
            modifier = Modifier.weight(1f).semantics {
                heading()
            }
        )
        IconAction(R.drawable.ic_info, "Before and after", actions.onCompare)
        IconAction(R.drawable.ic_share, "Share", actions.onShare)
    }
}

@Composable
private fun IconAction(@DrawableRes icon: Int, label: String, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(MinTouchTarget).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label }
    ) { Icon(painterResource(icon), contentDescription = null, tint = Color.Unspecified) }
}

/** "100% · actual pixels" (Figma node 37:124), or the zoom in percent. */
@Composable
private fun ZoomPill(percent: Int, modifier: Modifier) {
    val text = if (percent in ACTUAL_PIXELS) "100% · actual pixels" else "$percent%"
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.height(
            28.dp
        ).widthIn(min = 72.dp).background(CalotypeColor.Scrim75, RoundedCornerShape(CalotypeRadius.R14)).padding(horizontal = 16.dp)
    ) { Text(text, style = CalotypeType.Readout12Regular, color = CalotypeColor.TextPrimary) }
}

private val ACTUAL_PIXELS = 98..102
private const val MAX_DOTS = 5

/** Where this photo is among the others (Figma node 37:126): five dots at most. */
@Composable
private fun Dots(position: Int, count: Int, modifier: Modifier) {
    if (count < 2) return
    val shown = minOf(count, MAX_DOTS)
    val first = (position - shown / 2).coerceIn(0, count - shown)
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.semantics(mergeDescendants = true) { contentDescription = "Photo ${position + 1} of $count" }
    ) {
        for (i in first until first + shown) {
            Box(Modifier.size(6.dp).background(if (i == position) CalotypeColor.TextPrimary else CalotypeColor.BorderStrong, CircleShape))
        }
    }
}

/** The record line, "Record ›", and Share and Delete (Figma node 37:132). */
@Composable
private fun BottomBar(summary: RecordSummary?, enabled: Boolean, actions: ViewerActions, onRecord: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(CalotypeColor.Scrim80).navigationBarsPadding().padding(bottom = 12.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp).height(MinTouchTarget)
        ) {
            Text(
                summary?.let(::recordLine).orEmpty(),
                style = CalotypeType.Text12Regular,
                color = CalotypeColor.TextSecondary,
                modifier = Modifier.weight(1f)
            )
            if (summary != null) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.height(MinTouchTarget).clickable(role = Role.Button, onClick = onRecord).padding(horizontal = 12.dp)
                ) { Text("Record ›", style = CalotypeType.Text12Semibold, color = CalotypeColor.AccentDefault) }
            }
        }
        Row(horizontalArrangement = Arrangement.SpaceAround, modifier = Modifier.fillMaxWidth()) {
            BarAction(R.drawable.ic_share, "Share", CalotypeColor.TextPrimary, enabled, actions.onShare)
            BarAction(R.drawable.ic_trash, "Delete", CalotypeColor.DangerText, enabled, actions.onDelete)
        }
    }
}

/** A 72 × 56 icon-over-label action (Figma nodes 37:135, 37:153). */
@Composable
private fun BarAction(@DrawableRes icon: Int, label: String, color: Color, enabled: Boolean, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.size(
            width = 72.dp,
            height = 56.dp
        ).clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(top = 4.dp)
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = Color.Unspecified)
        Text(label, style = CalotypeType.Text11Regular, color = if (enabled) color else CalotypeColor.TextTertiary)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecordSheet(summary: RecordSummary, onClose: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onClose,
        containerColor = CalotypeColor.Surface1,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = {
            Box(
                Modifier.padding(
                    top = 10.dp,
                    bottom = 19.dp
                ).size(40.dp, 4.dp).background(CalotypeColor.BorderStrong, RoundedCornerShape(CalotypeRadius.R2))
            )
        }
    ) {
        PhotoRecordSheet(summary, onClose = onClose)
    }
}
