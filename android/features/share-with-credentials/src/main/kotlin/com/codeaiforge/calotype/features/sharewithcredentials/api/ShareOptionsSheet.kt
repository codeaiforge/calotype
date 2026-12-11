// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.sharewithcredentials.api

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.shared.ui.components.CalotypeSwitch
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType
import com.codeaiforge.calotype.shared.ui.theme.MinTouchTarget

private const val BYTES_PER_MB = 1_000_000.0

/**
 * What the sheet offers for one photo; [rawBytes] is null when no raw frames are kept, and
 * [hasLocation] says whether the saved photo carries a place.
 */
class ShareChoices(val options: ShareOptions, val rawBytes: Long?, val hasLocation: Boolean = false)

/**
 * Screen 29, Share options (Figma node 37:404): the content of the sheet the viewer opens from
 * Share. Include RAW shows only while the raw frames are kept; Remove location only when the photo
 * has a place (the DNG never carries one).
 */
@Composable
fun ShareOptionsSheet(choices: ShareChoices, onOptions: (ShareOptions) -> Unit, onCancel: () -> Unit, onShare: () -> Unit) {
    val o = choices.options
    Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
        Text(
            "Share photo",
            style = CalotypeType.Text18Semibold,
            color = CalotypeColor.TextPrimary,
            modifier = Modifier.padding(horizontal = 20.dp).semantics { heading() }
        )
        Text(
            "Format",
            style = CalotypeType.Text12Regular,
            color = CalotypeColor.TextSecondary,
            modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 2.dp)
        )
        FormatChoice(o.heic) { onOptions(o.withHeic(it)) }
        Column(Modifier.padding(top = 8.dp)) {
            choices.rawBytes?.let { bytes ->
                OptionRow("Include RAW (DNG)", "Adds about ${megabytes(bytes)} MB", o.includeRaw, divider = false) {
                    onOptions(o.copy(includeRaw = it))
                }
            }
            if (choices.hasLocation) {
                OptionRow("Remove location", "From the shared copy only", o.removeLocation, divider = choices.rawBytes != null) {
                    onOptions(o.copy(removeLocation = it))
                }
            }
            OptionRow(
                "Attach photo record",
                if (o.heic) "JPEG only: turning it on shares a JPEG" else "Content Credentials travel with the file",
                o.attachRecord,
                divider = choices.rawBytes != null || choices.hasLocation
            ) { onOptions(o.withRecord(it)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp)) {
            SheetButton("Cancel", filled = false, onCancel)
            SheetButton("Share", filled = true, onShare)
        }
    }
}

private fun megabytes(bytes: Long): Long = Math.round(bytes / BYTES_PER_MB).coerceAtLeast(1)

/** JPEG | HEIC · smaller (Figma node 37:408): a 40 dp track; each half is a 48 dp target. */
@Composable
private fun FormatChoice(heic: Boolean, onHeic: (Boolean) -> Unit) {
    Box(Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(MinTouchTarget), contentAlignment = Alignment.Center) {
        Box(
            Modifier.fillMaxWidth().height(40.dp)
                .background(CalotypeColor.BgCanvas, RoundedCornerShape(20.dp))
                .border(1.dp, CalotypeColor.BorderDefault, RoundedCornerShape(20.dp))
        )
        Row(Modifier.fillMaxWidth().fillMaxHeight().padding(horizontal = 2.dp).selectableGroup()) {
            Segment("JPEG", selected = !heic) { onHeic(false) }
            Segment("HEIC · smaller", selected = heic) { onHeic(true) }
        }
    }
}

@Composable
private fun RowScope.Segment(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.weight(1f).fillMaxHeight().selectable(selected, role = Role.RadioButton, onClick = onClick)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier =
            Modifier.fillMaxWidth().height(34.dp).then(
                if (selected) Modifier.background(CalotypeColor.AccentDefault, RoundedCornerShape(17.dp)) else Modifier
            )
        ) {
            Text(
                label,
                style = if (selected) CalotypeType.Text14Semibold else CalotypeType.Text14Regular,
                color = if (selected) CalotypeColor.BgCanvas else CalotypeColor.TextPrimary
            )
        }
    }
}

/** A 58 dp row: title, what it means, and its switch (Figma nodes 37:412, 37:423). */
@Composable
private fun OptionRow(title: String, detail: String, checked: Boolean, divider: Boolean, onChange: (Boolean) -> Unit) {
    if (divider) HorizontalDivider(Modifier.padding(horizontal = 20.dp), thickness = 1.dp, color = CalotypeColor.Surface5)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().height(58.dp).padding(start = 20.dp, end = 16.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = CalotypeType.Text14Regular, color = CalotypeColor.TextPrimary)
            Text(detail, style = CalotypeType.Text12Regular, color = CalotypeColor.TextSecondary)
        }
        CalotypeSwitch(checked = checked, onCheckedChange = onChange, label = title)
    }
}

/** Cancel (outlined) and Share (amber), 48 dp, equal width (Figma nodes 37:429, 37:431). */
@Composable
private fun RowScope.SheetButton(label: String, filled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier =
        Modifier.weight(1f).height(MinTouchTarget)
            .then(
                if (filled) {
                    Modifier.background(
                        CalotypeColor.AccentDefault,
                        shape
                    )
                } else {
                    Modifier.border(1.dp, CalotypeColor.BorderStrong, shape)
                }
            )
            .clickable(role = Role.Button, onClick = onClick)
    ) {
        Text(label, style = CalotypeType.Text15Semibold, color = if (filled) CalotypeColor.BgCanvas else CalotypeColor.TextPrimary)
    }
}
