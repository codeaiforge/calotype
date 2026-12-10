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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.entities.processingrecord.api.RecordSummary
import com.codeaiforge.calotype.shared.ui.components.BackButton
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeRadius
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType
import com.codeaiforge.calotype.shared.ui.theme.MinTouchTarget
import com.codeaiforge.calotype.widgets.compareslider.api.CompareSlider
import com.codeaiforge.calotype.widgets.photorecord.api.PhotoRecordCard
import com.codeaiforge.calotype.widgets.photorecord.api.PhotoRecordSheet

/**
 * Screen 2, Review — before/after (Figma node 4:95), with the record sheet of screen 14 (node
 * 8:179). Share, Edit and Keep RAW arrive with their features (M9); until then only Delete shows.
 * The location line arrives with the location opt-in; the subtitle names the lens.
 */
@Composable
fun ReviewScreen(
    title: String,
    before: ImageBitmap?,
    after: ImageBitmap?,
    summary: RecordSummary?,
    onBack: () -> Unit,
    onDelete: () -> Unit,
    message: String? = null
) {
    var recordOpen by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxSize()
            .background(CalotypeColor.BgCanvas)
            .verticalScroll(rememberScrollState())
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.statusBarsPadding().padding(start = 10.dp).height(52.dp)) {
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
        CompareSlider(before, after, Modifier.fillMaxWidth().height(440.dp))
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
        Box(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 24.dp), contentAlignment = Alignment.Center) {
            OutlinedAction("Delete") { confirmDelete = true }
        }
    }
    if (recordOpen && summary != null) RecordSheet(summary) { recordOpen = false }
    if (confirmDelete) {
        ConfirmDelete(
            onConfirm = {
                confirmDelete = false
                onDelete()
            },
            onDismiss = { confirmDelete = false }
        )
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

@Composable
private fun ConfirmDelete(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CalotypeColor.Surface2,
        title = { Text("Delete this photo?", style = CalotypeType.Text15Semibold, color = CalotypeColor.TextPrimary) },
        text = {
            Text(
                "It is removed from the phone's gallery, together with its record.",
                style = CalotypeType.Text13Regular,
                color = CalotypeColor.TextSecondary
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("Delete", style = CalotypeType.Text14Semibold, color = CalotypeColor.AccentDefault) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", style = CalotypeType.Text14Regular, color = CalotypeColor.TextPrimary) }
        }
    )
}

/** Figma: Review / Actions buttons (88×44, border/strong, radius 22); 48 dp tall for touch. */
@Composable
private fun OutlinedAction(label: String, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier =
        Modifier
            .size(width = 88.dp, height = MinTouchTarget)
            .border(1.dp, CalotypeColor.BorderStrong, RoundedCornerShape(CalotypeRadius.R22))
            .clickable(role = Role.Button, onClick = onClick)
    ) {
        Text(label, style = CalotypeType.Text14Regular, color = CalotypeColor.TextPrimary)
    }
}
