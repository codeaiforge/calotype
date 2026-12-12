// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.review.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codeaiforge.calotype.entities.processingrecord.api.RecordSummary
import com.codeaiforge.calotype.shared.ui.R
import com.codeaiforge.calotype.shared.ui.components.BackButton
import com.codeaiforge.calotype.shared.ui.components.CalotypeSheet
import com.codeaiforge.calotype.shared.ui.components.UndoSnackbar
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeRadius
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType
import com.codeaiforge.calotype.shared.ui.theme.MinTouchTarget
import com.codeaiforge.calotype.widgets.compareslider.api.CompareSlider
import com.codeaiforge.calotype.widgets.photorecord.api.PhotoRecordCard
import com.codeaiforge.calotype.widgets.photorecord.api.PhotoRecordSheet

/**
 * Screen 2, Review — before/after (Figma node 4:95), with the record sheet of screen 14 (node
 * 8:179). Edit hands the photo to another app (screen 39); Keep RAW arrives with #65, and Share
 * stays in the viewer's bottom bar (one Share button).
 * Delete is recoverable, so it gets Undo (screen 19) rather than a dialog (Figma confirmation rule).
 * The location line arrives with the location opt-in; the subtitle names the lens.
 * When the frames could not be combined (screen 37, node 39:504) a banner says so above the
 * comparison, whose photo side reads "Not merged", and the card reads "1 of N (merge failed)".
 */
@Composable
fun ReviewScreen(
    title: String,
    before: ImageBitmap?,
    after: ImageBitmap?,
    summary: RecordSummary?,
    onBack: () -> Unit,
    onDelete: () -> Unit,
    onEdit: () -> Unit = {},
    message: String? = null,
    trashed: Boolean = false,
    onUndo: () -> Unit = {},
    onTrashSettled: () -> Unit = {},
    /** The frames could not be combined: the photo is the sharpest single frame (screen 37, #83). */
    mergeFailed: Boolean = false
) {
    var recordOpen by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxSize()
            .background(CalotypeColor.BgCanvas)
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
    ) {
        TopBar(title, onBack)
        // Above the comparison, not over it: its labels stay visible and TalkBack reads it first.
        if (mergeFailed) MergeFailedBanner(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp))
        CompareSlider(before, after, Modifier.fillMaxWidth().height(440.dp), merged = !mergeFailed)
        Text(
            if (before != null) "Drag across the photo to compare" else "The single-frame comparison is not available for this photo",
            style = CalotypeType.Text12Regular,
            color = CalotypeColor.TextSecondary,
            modifier = Modifier.padding(start = 20.dp, top = 10.dp, bottom = 13.dp)
        )
        if (summary != null) {
            PhotoRecordCard(summary, onFullRecord = { recordOpen = true }, modifier = Modifier.padding(horizontal = 16.dp))
        }
        message?.let {
            Text(
                it,
                style = CalotypeType.Text12Regular,
                color = CalotypeColor.AccentDefault,
                modifier = Modifier.padding(start = 20.dp, top = 12.dp)
            )
        }
        // Figma screen 19: delete moves the photo to the trash; Undo brings it back.
        if (trashed) {
            UndoSnackbar(
                "Photo moved to trash",
                onUndo = onUndo,
                onTimeout = onTrashSettled,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp)
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(31.dp, Alignment.CenterHorizontally),
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 24.dp)
        ) {
            OutlinedAction("Edit", enabled = !trashed, onClick = onEdit)
            OutlinedAction("Delete", enabled = !trashed, onClick = onDelete)
        }
    }
    if (recordOpen && summary != null) RecordSheet(summary) { recordOpen = false }
}

@Composable
private fun RecordSheet(summary: RecordSummary, onClose: () -> Unit) {
    CalotypeSheet(onClose) { PhotoRecordSheet(summary, onClose = onClose) }
}

/** Back, the capture time and the lens (Figma node 4:96). */
@Composable
private fun TopBar(title: String, onBack: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.statusBarsPadding().padding(start = 10.dp).height(52.dp)
    ) {
        BackButton(onClick = onBack)
        Spacer(Modifier.width(6.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                title,
                style = CalotypeType.Text15Semibold,
                color = CalotypeColor.TextPrimary,
                modifier = Modifier.semantics {
                    heading()
                }
            )
            Text("1× main", style = CalotypeType.Text12Regular, color = CalotypeColor.TextSecondary)
        }
    }
}

/**
 * Screen 37's banner above the comparison (Figma node 39:556): what happened and what is kept.
 * One TalkBack stop, a heading, announced when it appears. It promises no re-develop: kept bursts
 * expire, and frames that did not match fail again.
 */
@Composable
private fun MergeFailedBanner(modifier: Modifier) {
    val shape = RoundedCornerShape(CalotypeRadius.R14)
    Row(
        modifier
            .fillMaxWidth()
            .background(CalotypeColor.WarningSurface, shape)
            .border(1.dp, CalotypeColor.WarningBorder, shape)
            .padding(start = 13.dp, end = 17.dp, top = 12.dp, bottom = 15.dp)
            .semantics(mergeDescendants = true) {
                heading()
                liveRegion = LiveRegionMode.Polite
            }
    ) {
        Icon(
            painterResource(R.drawable.ic_alert),
            contentDescription = null,
            tint = Color.Unspecified,
            modifier = Modifier.padding(top = 1.dp).size(20.dp)
        )
        Spacer(Modifier.width(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Frames could not be combined", style = CalotypeType.Text14Semibold, color = CalotypeColor.StatusWarningSubtle)
            Text(
                "We kept the sharpest single frame.",
                style = CalotypeType.Text12Regular.copy(lineHeight = 16.sp),
                color = CalotypeColor.WarningBody
            )
        }
    }
}

/** Figma: Review / Actions buttons (88×44, border/strong, radius 22); 48 dp tall for touch. */
@Composable
private fun OutlinedAction(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier =
        Modifier
            .size(width = 88.dp, height = MinTouchTarget)
            .border(1.dp, CalotypeColor.BorderStrong, RoundedCornerShape(CalotypeRadius.R22))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
    ) {
        Text(label, style = CalotypeType.Text14Regular, color = if (enabled) CalotypeColor.TextPrimary else CalotypeColor.TextTertiary)
    }
}
