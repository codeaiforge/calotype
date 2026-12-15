// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.gallery.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.entities.processingrecord.api.CaptureMode
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType

/** What the Photos filters (Figma 6:110) sort by, in the chips' order. */
enum class PhotoKind(val label: String) {
    /** Its RAW frames are still kept (re-developable). */
    Raw("RAW"),

    /** Taken in Night; the record's capture mode says so. */
    Night("Night"),

    /** Taken in Assist; the record's capture mode says so. */
    Assist("Assist"),

    /** Taken in Portrait; the record's capture mode says so. */
    Portrait("Portrait")
}

/** The kinds a photo is, from its record's [mode] and whether its RAW frames are kept. */
fun photoKinds(mode: CaptureMode, rawKept: Boolean): Set<PhotoKind> = buildSet {
    if (rawKept) add(PhotoKind.Raw)
    if (mode == CaptureMode.Night) add(PhotoKind.Night)
    if (mode == CaptureMode.Assist) add(PhotoKind.Assist)
    if (mode == CaptureMode.Portrait) add(PhotoKind.Portrait)
}

/** The filter chips: [kinds] that have photos behind them, [selected] (null = All). */
class GalleryFilters(val kinds: List<PhotoKind>, val selected: PhotoKind?, val onSelect: (PhotoKind?) -> Unit)

/** Chip shape and size from Figma 6:111: 36 dp tall, radius 18. */
private val ChipShape = RoundedCornerShape(18.dp)
private val ChipHeight = 36.dp

/** All, then each kind; one is selected. Shown only when some kind has photos. */
@Composable
internal fun FilterRow(filters: GalleryFilters) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier =
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp)
            .selectableGroup()
    ) {
        FilterChip("All", filters.selected == null) { filters.onSelect(null) }
        filters.kinds.forEach { kind -> FilterChip(kind.label, filters.selected == kind) { filters.onSelect(kind) } }
    }
}

/** Selected: amber fill, canvas label; otherwise a strong outline. 48 dp tall to touch. */
@Composable
private fun FilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier =
        Modifier
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .semantics { stateDescription = if (selected) "Selected" else "Not selected" }
            .minimumInteractiveComponentSize()
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier =
            Modifier
                .height(ChipHeight)
                .then(if (selected) Modifier.background(CalotypeColor.AccentDefault, ChipShape) else Modifier)
                .border(1.dp, if (selected) CalotypeColor.AccentDefault else CalotypeColor.BorderStrong, ChipShape)
                .padding(horizontal = 14.dp)
        ) {
            Text(label, style = CalotypeType.Text13Regular, color = if (selected) CalotypeColor.BgCanvas else CalotypeColor.TextPrimary)
        }
    }
}
