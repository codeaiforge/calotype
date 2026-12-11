// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.gallery.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.shared.ui.R
import com.codeaiforge.calotype.shared.ui.components.CalotypeDialog
import com.codeaiforge.calotype.shared.ui.components.DialogTone
import com.codeaiforge.calotype.shared.ui.components.PageTopBar
import com.codeaiforge.calotype.shared.ui.components.UndoSnackbar
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeRadius
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType
import com.codeaiforge.calotype.shared.ui.theme.MinTouchTarget

/**
 * Screen 8, Photos (Figma node 6:104): a 3-column grid of 126 dp tiles with 3 dp gaps, newest
 * first, under the re-develop banner (6:119) when kept photos can be re-developed, and over the
 * kept-frames footer (6:163). [filters] (6:110) show under the top bar while some kind has photos;
 * [tiles] are already filtered.
 * Long-press starts [selection] (screen 26); [undo] offers Undo after photos were deleted.
 */
@Composable
fun GalleryScreen(
    tiles: List<Tile>,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    kept: KeptSummary? = null,
    onRedevelop: () -> Unit = {},
    onFreeKept: () -> Unit = {},
    selection: GallerySelection? = null,
    undo: UndoNotice? = null,
    trash: TrashEntry? = null,
    filters: GalleryFilters? = null
) {
    val selecting = selection?.active == true
    Column(Modifier.fillMaxSize().background(CalotypeColor.BgCanvas)) {
        if (selecting) SelectionTopBar(selection!!) else PhotosTopBar(onBack, trash)
        if (!selecting && filters != null && filters.kinds.isNotEmpty()) FilterRow(filters)
        if (kept != null && kept.redevelopable > 0) RedevelopBanner(kept, onRedevelop)
        if (tiles.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "No photos yet. Photos you take appear here.",
                    style = CalotypeType.Text13Regular,
                    color = CalotypeColor.TextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(32.dp)
                )
            }
            return@Column
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
            contentPadding = PaddingValues(start = 3.dp, end = 3.dp, top = 8.dp, bottom = 3.dp),
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            items(tiles, key = { it.key }) { tile -> PhotoTile(tile, selection, onOpen) }
        }
        undo?.let { UndoSnackbar(it.message, onUndo = it.onUndo, onTimeout = it.onTimeout, modifier = Modifier.padding(16.dp)) }
        if (selecting) {
            SelectionBar(selection!!)
        } else {
            if (kept != null) StorageFooter(kept, onFreeKept)
            Spacer(Modifier.navigationBarsPadding())
        }
    }
}

/** Recently deleted: how many photos are in the trash, and opening it. */
class TrashEntry(val count: Int, val onOpen: () -> Unit)

/** "Photos" with, while the trash holds photos, a trash button to Recently deleted (screen 27). */
@Composable
private fun PhotosTopBar(onBack: () -> Unit, trash: TrashEntry?) {
    Box(Modifier.fillMaxWidth()) {
        PageTopBar("Photos", onBack)
        if (trash != null && trash.count > 0) {
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(end = 4.dp)
                    .size(MinTouchTarget)
                    .clickable(role = Role.Button, onClick = trash.onOpen)
                    .semantics { contentDescription = "Recently deleted, ${trash.count} photos" }
            ) { Icon(painterResource(R.drawable.ic_trash), contentDescription = null, tint = Color.Unspecified) }
        }
    }
}

/** "N photos moved to trash" with Undo, after a deletion. */
class UndoNotice(val message: String, val onUndo: () -> Unit, val onTimeout: () -> Unit)

/** One tile: opens the photo, or toggles it while selecting; long-press starts selecting. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoTile(tile: Tile, selection: GallerySelection?, onOpen: (String) -> Unit) {
    val selecting = selection?.active == true
    val selected = selection?.keys?.contains(tile.key) == true
    Box(
        Modifier
            .aspectRatio(1f)
            .background(CalotypeColor.BorderDefault)
            .combinedClickable(
                role = Role.Button,
                onLongClickLabel = "Select",
                onLongClick = selection?.let { s -> { s.onToggle(tile.key) } },
                onClick = { if (selecting) selection!!.onToggle(tile.key) else onOpen(tile.key) }
            ).semantics {
                contentDescription = tile.label
                if (selecting) {
                    this.selected = selected
                    stateDescription = if (selected) "Selected" else "Not selected"
                }
            }
    ) {
        tile.thumbnail()?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        if (selecting) SelectionMarks(selected)
    }
}

/** Banner text and border: raw colours in Figma (node 6:119), no variables yet. */
private val BannerBody = Color(0xFFD6C9A8)
private val BannerBorder = Color(0xFF5C4A12)

@Composable
private fun RedevelopBanner(kept: KeptSummary, onRedevelop: () -> Unit) {
    val n = kept.redevelopable
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier =
        Modifier
            .padding(horizontal = 12.dp)
            .fillMaxWidth()
            .background(CalotypeColor.AccentSubtle, RoundedCornerShape(CalotypeRadius.R14))
            .border(1.dp, BannerBorder, RoundedCornerShape(CalotypeRadius.R14))
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                if (n == 1) "1 photo can be re-developed" else "$n photos can be re-developed",
                style = CalotypeType.Text14Semibold,
                color = CalotypeColor.TextPrimary
            )
            Text(kept.whatChanged, style = CalotypeType.Text12Regular, color = BannerBody)
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier =
            Modifier
                .heightIn(min = MinTouchTarget)
                .background(CalotypeColor.AccentDefault, RoundedCornerShape(CalotypeRadius.R22))
                .clickable(role = Role.Button, onClick = onRedevelop)
                .padding(horizontal = 16.dp)
        ) {
            Text("Re-develop", style = CalotypeType.Text14Semibold, color = CalotypeColor.BgCanvas)
        }
    }
}

@Composable
private fun StorageFooter(kept: KeptSummary, onFreeKept: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp)
    ) {
        Text(
            "Kept raw frames: ${kept.size}",
            style = CalotypeType.Text12Regular,
            color = CalotypeColor.TextSecondary,
            modifier = Modifier.weight(1f)
        )
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.sizeIn(minWidth = MinTouchTarget, minHeight = MinTouchTarget).clickable(role = Role.Button) {
                confirm = true
            }
        ) {
            Text(
                "Manage",
                style = CalotypeType.Text12Semibold,
                color = CalotypeColor.AccentDefault,
                modifier = Modifier.padding(horizontal = 12.dp)
            )
        }
    }
    if (confirm) {
        val photos = if (kept.photos == 1) "this photo" else "these ${kept.photos} photos"
        // Figma screen 21: irreversible, so a dialog (destructive tone).
        CalotypeDialog(
            title = "Delete kept raw frames?",
            body = "Frees ${kept.size}. Your finished photos stay, but $photos can no longer be re-developed. This can\u2019t be undone.",
            confirmLabel = "Delete frames",
            tone = DialogTone.Destructive,
            onConfirm = {
                confirm = false
                onFreeKept()
            },
            onDismiss = { confirm = false }
        )
    }
}
