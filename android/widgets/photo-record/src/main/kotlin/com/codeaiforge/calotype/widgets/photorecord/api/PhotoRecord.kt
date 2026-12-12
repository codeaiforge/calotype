// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.widgets.photorecord.api

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codeaiforge.calotype.entities.processingrecord.api.RecordSummary
import com.codeaiforge.calotype.entities.processingrecord.api.framesMergedText
import com.codeaiforge.calotype.entities.processingrecord.api.mergeFailedText
import com.codeaiforge.calotype.entities.processingrecord.api.processingText
import com.codeaiforge.calotype.entities.processingrecord.api.shutterText
import com.codeaiforge.calotype.shared.ui.R
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeRadius
import com.codeaiforge.calotype.shared.ui.theme.CalotypeTheme
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType
import com.codeaiforge.calotype.shared.ui.theme.MinTouchTarget

/*
 * The photo record, short and full (Figma: Review — before/after / Photo record card, node 4:124;
 * Photo record + Content Credentials / Record sheet, node 8:182). Every line comes from the
 * ProcessingRecord, including whether Content Credentials were attached (node 8:207).
 */

private fun RecordSummary.toneText() = if (globalTone) "Global tone curve" else "Tone curve"

private fun RecordSummary.whiteBalanceText() = if (learnedWhiteBalance) "Learned" else "Camera's estimate"

/** The review screen's summary card; [onFullRecord] opens the sheet. */
@Composable
fun PhotoRecordCard(summary: RecordSummary, onFullRecord: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .background(CalotypeColor.Surface1, RoundedCornerShape(CalotypeRadius.R16))
            .padding(start = 16.dp, end = 16.dp, top = 14.dp)
    ) {
        Text("What was done to this photo", style = CalotypeType.Text13Semibold, color = CalotypeColor.TextPrimary)
        Spacer(Modifier.height(13.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Fact("Frames merged", summary.framesMergedText(), CalotypeType.Readout16Regular, Modifier.weight(1f))
            Fact("Processing", summary.processingText(), CalotypeType.Readout16Regular, Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Fact("Tone", summary.toneText(), CalotypeType.Text13Regular, Modifier.weight(1f))
            Fact("White balance", summary.whiteBalanceText(), CalotypeType.Text13Regular, Modifier.weight(1f))
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = MinTouchTarget)) {
            Text(
                if (summary.generative) "" else "No detail was invented",
                style = CalotypeType.Text11Regular,
                color = CalotypeColor.TextSecondary,
                modifier = Modifier.weight(1f)
            )
            Box(
                contentAlignment = Alignment.CenterEnd,
                modifier = Modifier.heightIn(min = MinTouchTarget).clickable(role = Role.Button, onClick = onFullRecord)
            ) {
                Text("Full record ›", style = CalotypeType.Text12Semibold, color = CalotypeColor.AccentDefault)
            }
        }
    }
}

@Composable
private fun Fact(label: String, value: String, valueStyle: TextStyle, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = CalotypeType.Text12Regular, color = CalotypeColor.TextSecondary)
        Text(value, style = valueStyle, color = CalotypeColor.TextPrimary, maxLines = 1)
    }
}

private data class RecordStep(val done: Boolean, val title: String, val detail: String)

private fun RecordSummary.steps(): List<RecordStep> = buildList {
    add(RecordStep(true, "Captured · $framesCaptured raw frames", "Main camera, ${shutterText()}, ISO $iso"))
    if (framesMerged > 1) add(RecordStep(true, "Combined", "$framesMerged frames aligned and averaged to cut noise"))
    // #83: why, in words fixed per failure class (the record keeps only the class).
    mergeFailedText()?.let { add(RecordStep(false, "Not combined · kept the sharpest frame", it)) }
    val wb = if (learnedWhiteBalance) "learned white balance" else "camera white balance"
    add(RecordStep(true, "Tone and colour", "Global tone curve · $wb"))
    if (!generative) add(RecordStep(true, "No generative AI", "No content added, removed or invented"))
    add(RecordStep(false, "Not edited since capture", "Edits will be listed here"))
}

/** The record sheet's content: "How this photo was made", one line per step. */
@Composable
fun PhotoRecordSheet(summary: RecordSummary, onClose: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                "How this photo was made",
                style = CalotypeType.Text18Semibold,
                color = CalotypeColor.TextPrimary,
                modifier = Modifier.weight(1f).semantics { heading() }
            )
            Box(
                contentAlignment = Alignment.CenterEnd,
                modifier = Modifier.heightIn(min = MinTouchTarget).clickable(role = Role.Button, onClick = onClose)
            ) {
                Text("Close", style = CalotypeType.Text14Regular, color = CalotypeColor.AccentDefault)
            }
        }
        for (step in summary.steps()) StepRow(step)
        summary.credentials?.let { Credentials(it) }
    }
}

/** Card for credentials that were attached; the signature's level is said as it is. */
@Composable
private fun Credentials(credentials: RecordSummary.Credentials) {
    val shape = RoundedCornerShape(CalotypeRadius.R14)
    Column(
        Modifier
            .padding(top = 8.dp)
            .fillMaxWidth()
            .background(CalotypeColor.PositiveSurface, shape)
            .border(1.dp, CalotypeColor.PositiveBorder, shape)
            .padding(14.dp)
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(painterResource(R.drawable.ic_shield_check), contentDescription = null, tint = Color.Unspecified)
            Text("Content Credentials attached", style = CalotypeType.Text14Semibold, color = CalotypeColor.PositiveText)
        }
        Text(
            "Signed on this phone. Any later edit, by this app or another, shows up when the record is checked. " +
                if (credentials.strongBox) {
                    "The key is kept in this phone’s dedicated security chip."
                } else {
                    "This phone has no dedicated security chip, so the signature is a basic-level one."
                },
            style = CalotypeType.Text12Regular.copy(lineHeight = 17.4.sp),
            color = CalotypeColor.PositiveBody
        )
    }
}

@Composable
private fun StepRow(step: RecordStep) {
    Row(Modifier.fillMaxWidth().heightIn(min = 49.dp).padding(bottom = 4.dp).semantics(mergeDescendants = true) {}) {
        Box(
            Modifier
                .padding(top = 13.dp)
                .size(10.dp)
                .background(if (step.done) CalotypeColor.StatusPositive else CalotypeColor.TextTertiary, CircleShape)
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(step.title, style = CalotypeType.Text14Regular, color = CalotypeColor.TextPrimary)
            Text(step.detail, style = CalotypeType.Text12Regular, color = CalotypeColor.TextSecondary)
        }
    }
}

private val previewSummary =
    RecordSummary(
        12, 12, 8_333_333, 400, 4180.0, learnedWhiteBalance = false, globalTone = true, generative = false, referenceIndex = 0,
        credentials = RecordSummary.Credentials(strongBox = false)
    )

@Preview
@Composable
private fun PhotoRecordCardPreview() = CalotypeTheme { PhotoRecordCard(previewSummary, onFullRecord = {}) }

@Preview
@Composable
private fun PhotoRecordSheetPreview() = CalotypeTheme {
    Box(Modifier.background(CalotypeColor.Surface1)) { PhotoRecordSheet(previewSummary, onClose = {}) }
}
