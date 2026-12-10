// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.redevelop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.shared.ui.components.PageTopBar
import com.codeaiforge.calotype.shared.ui.components.UndoSnackbar
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeRadius
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType
import com.codeaiforge.calotype.shared.ui.theme.MinTouchTarget

enum class RowStatus(val label: String) { Waiting("Waiting"), Working("Working"), Done("Done"), Failed("Failed") }

/** One kept photo in the list: title, "12 frames kept · 3 Dec", and its re-develop status. */
class JobRow(val key: String, val title: String, val detail: String, val status: RowStatus, val thumbnail: @Composable () -> ImageBitmap?)

/** The old and new version of the selected photo, with their version labels. */
class Comparison(val oldLabel: String, val newLabel: String, val old: ImageBitmap?, val new: ImageBitmap?)

/** "Done" pill: raw colours in Figma (node 7:154), no variables yet. */
private val DoneFill = Color(0xFF14331F)
private val DoneInk = Color(0xFF86EFAC)

/**
 * Screen 12, Re-develop (Figma node 7:130), and 23 after "Use new versions" (17:367): the old and
 * new version side by side, what changes, each kept photo's status, and the choice. [snackbar]
 * is the Undo message after a choice; the buttons wait until a photo is done.
 */
@Composable
fun RedevelopScreen(
    rows: List<JobRow>,
    comparison: Comparison?,
    whatChangedTitle: String,
    whatChanged: String,
    snackbar: String?,
    onSelect: (String) -> Unit,
    onUseNew: () -> Unit,
    onKeepBoth: () -> Unit,
    onUndo: () -> Unit,
    onSnackbarDone: () -> Unit,
    onBack: () -> Unit
) {
    Column(Modifier.fillMaxSize().background(CalotypeColor.BgCanvas).navigationBarsPadding()) {
        PageTopBar("Re-develop", onBack, style = CalotypeType.Readout22Semibold)
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)
        ) {
            Text(
                "These photos kept their raw frames. The newer version combines the same frames again. " +
                    "Nothing new is added to the picture.",
                style = CalotypeType.Text13Regular,
                color = CalotypeColor.TextBody,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
            if (rows.isEmpty() && snackbar == null) {
                Text("No kept photos need re-developing.", style = CalotypeType.Text13Regular, color = CalotypeColor.TextSecondary)
            }
            comparison?.let { Versions(it) }
            WhatChanges(whatChangedTitle, whatChanged)
            rows.forEach { Job(it, onSelect) }
        }
        if (snackbar != null) {
            UndoSnackbar(
                snackbar,
                onUndo = onUndo,
                onTimeout = onSnackbarDone,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        } else {
            Actions(enabled = rows.any { it.status == RowStatus.Done }, onUseNew, onKeepBoth)
        }
    }
}

@Composable
private fun Versions(c: Comparison) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Panel(
            c.oldLabel,
            c.old,
            CalotypeColor.Surface3,
            CalotypeColor.Scrim80,
            CalotypeColor.TextPrimary,
            "Old version",
            Modifier.weight(1f)
        )
        Panel(
            c.newLabel,
            c.new,
            CalotypeColor.BorderDefault,
            CalotypeColor.AccentDefault,
            CalotypeColor.BgCanvas,
            "New version",
            Modifier.weight(1f)
        )
    }
}

@Composable
private fun Panel(label: String, image: ImageBitmap?, fill: Color, badge: Color, ink: Color, name: String, modifier: Modifier) {
    Box(
        modifier
            .aspectRatio(181f / 240f)
            .clip(RoundedCornerShape(CalotypeRadius.R12))
            .background(fill)
            .semantics { contentDescription = "$name, $label" }
    ) {
        if (image != null) {
            Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Text(name, style = CalotypeType.Text12Regular, color = CalotypeColor.TextTertiary, modifier = Modifier.align(Alignment.Center))
        }
        Text(
            label,
            style = CalotypeType.Text11Semibold,
            color = ink,
            modifier = Modifier.padding(
                8.dp
            ).background(badge, RoundedCornerShape(CalotypeRadius.R6)).padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun WhatChanges(title: String, body: String) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().background(CalotypeColor.Surface1, RoundedCornerShape(CalotypeRadius.R14)).padding(14.dp)
    ) {
        Text(title, style = CalotypeType.Text13Semibold, color = CalotypeColor.TextPrimary)
        Text(body, style = CalotypeType.Text12Regular, color = CalotypeColor.TextBody)
    }
}

@Composable
private fun Job(row: JobRow, onSelect: (String) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier =
        Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .background(CalotypeColor.Surface1, RoundedCornerShape(CalotypeRadius.R12))
            .clickable(role = Role.Button) { onSelect(row.key) }
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(CalotypeRadius.R8)).background(CalotypeColor.BorderDefault)) {
            row.thumbnail()?.let {
                Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
        Column(Modifier.weight(1f)) {
            Text(row.title, style = CalotypeType.Text13Regular, color = CalotypeColor.TextPrimary)
            Text(row.detail, style = CalotypeType.Text12Regular, color = CalotypeColor.TextSecondary)
        }
        val (fill, ink) =
            when (row.status) {
                RowStatus.Done -> DoneFill to DoneInk
                RowStatus.Working -> CalotypeColor.AccentSubtle to CalotypeColor.AccentDefault
                RowStatus.Waiting, RowStatus.Failed -> CalotypeColor.Surface5 to CalotypeColor.TextBody
            }
        Text(
            row.status.label,
            style = CalotypeType.Text12Semibold,
            color = ink,
            modifier = Modifier.background(fill, RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun Actions(enabled: Boolean, onUseNew: () -> Unit, onKeepBoth: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth().padding(12.dp)) {
        val shape = RoundedCornerShape(CalotypeRadius.R24)
        Box(
            contentAlignment = Alignment.Center,
            modifier =
            Modifier
                .weight(1f)
                .heightIn(min = MinTouchTarget)
                .background(if (enabled) CalotypeColor.AccentDefault else CalotypeColor.Surface5, shape)
                .clickable(enabled = enabled, role = Role.Button, onClick = onUseNew)
        ) {
            Text(
                "Use new versions",
                style = CalotypeType.Text14Semibold,
                color = if (enabled) CalotypeColor.BgCanvas else CalotypeColor.TextDisabled
            )
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier =
            Modifier
                .weight(1f)
                .heightIn(min = MinTouchTarget)
                .border(1.dp, CalotypeColor.BorderStrong, shape)
                .clickable(enabled = enabled, role = Role.Button, onClick = onKeepBoth)
        ) {
            Text(
                "Keep both",
                style = CalotypeType.Text14Regular,
                color = if (enabled) CalotypeColor.TextPrimary else CalotypeColor.TextDisabled
            )
        }
    }
}
