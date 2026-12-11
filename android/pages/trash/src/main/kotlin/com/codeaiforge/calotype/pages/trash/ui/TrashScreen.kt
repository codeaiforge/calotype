// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.trash.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.codeaiforge.calotype.shared.ui.components.CalotypeDialog
import com.codeaiforge.calotype.shared.ui.components.DialogTone
import com.codeaiforge.calotype.shared.ui.components.PageTopBar
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeRadius
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType
import com.codeaiforge.calotype.shared.ui.theme.MinTouchTarget

/** One deleted photo: its key, when it was taken, days until it is deleted for good, thumbnail. */
class TrashTile(val key: String, val title: String, val daysLeft: Int, val thumbnail: @Composable () -> ImageBitmap?)

/** What screen 27's buttons do. */
class TrashActions(
    val onBack: () -> Unit,
    val onRestore: (String) -> Unit,
    val onDeleteForGood: (String) -> Unit,
    val onRestoreAll: () -> Unit,
    val onDeleteAll: () -> Unit
)

private const val TRASH_COLUMNS = 3

/** "29 days", "1 day". */
fun daysLabel(days: Int) = if (days == 1) "1 day" else "$days days"

/**
 * Screen 27, Recently deleted (Figma node 37:267): deleted photos with the days left before the
 * system deletes them for good. Restoring is safe and does not ask; deleting for good cannot be
 * undone, so it asks once (Figma confirmation rule).
 */
@Composable
fun TrashScreen(tiles: List<TrashTile>, actions: TrashActions) {
    var open by remember { mutableStateOf<TrashTile?>(null) }
    var confirm by remember { mutableStateOf<(() -> Unit)?>(null) }
    var confirmCount by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize().background(CalotypeColor.BgCanvas)) {
        PageTopBar("Recently deleted", actions.onBack)
        Text(
            "Photos stay here for 30 days, then they are deleted for good, together with their kept raw frames.",
            style = CalotypeType.Text13Regular,
            color = CalotypeColor.TextBody,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
        )
        if (tiles.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("Nothing here.", style = CalotypeType.Text13Regular, color = CalotypeColor.TextSecondary)
            }
            return@Column
        }
        TrashGrid(tiles, Modifier.weight(1f).fillMaxWidth()) { open = it }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            PillButton("Restore all", CalotypeColor.TextPrimary, Modifier.weight(1f), actions.onRestoreAll)
            PillButton("Delete all", CalotypeColor.DangerText, Modifier.weight(1f)) {
                confirmCount = tiles.size
                confirm = actions.onDeleteAll
            }
        }
    }
    open?.let { t ->
        PhotoSheet(t, onDismiss = { open = null }, onRestore = {
            open = null
            actions.onRestore(t.key)
        }) {
            open = null
            confirmCount = 1
            confirm = { actions.onDeleteForGood(t.key) }
        }
    }
    confirm?.let { go ->
        CalotypeDialog(
            title = if (confirmCount == 1) "Delete this photo for good?" else "Delete $confirmCount photos for good?",
            body = "They are removed from your phone with their kept raw frames. This can’t be undone.",
            confirmLabel = "Delete for good",
            tone = DialogTone.Destructive,
            onConfirm = {
                confirm = null
                go()
            },
            onDismiss = { confirm = null }
        )
    }
}

/** The deleted photos, three across, with the hint underneath. */
@Composable
private fun TrashGrid(tiles: List<TrashTile>, modifier: Modifier, onOpen: (TrashTile) -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(TRASH_COLUMNS),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
        contentPadding = PaddingValues(3.dp),
        modifier = modifier
    ) {
        items(tiles, key = { it.key }) { t -> DeletedTile(t) { onOpen(t) } }
        item(span = { GridItemSpan(TRASH_COLUMNS) }) {
            Text(
                "Tap a photo to restore it or delete it for good.",
                style = CalotypeType.Text12Regular,
                color = CalotypeColor.TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp)
            )
        }
    }
}

/** A tile with its "29 days" badge (Figma node 37:276); the last day in danger red. */
@Composable
private fun DeletedTile(t: TrashTile, onClick: () -> Unit) {
    Box(
        Modifier
            .aspectRatio(1f)
            .background(CalotypeColor.BorderDefault)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Deleted photo, ${t.title}, ${daysLabel(t.daysLeft)} left" }
    ) {
        t.thumbnail()?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        Box(
            Modifier.align(Alignment.BottomStart).padding(6.dp).background(CalotypeColor.Scrim80, RoundedCornerShape(CalotypeRadius.R6))
                .padding(horizontal = 6.dp, vertical = 2.dp)
        ) {
            Text(
                daysLabel(t.daysLeft),
                style = CalotypeType.Text11Regular,
                color = if (t.daysLeft <= 1) CalotypeColor.DangerText else CalotypeColor.TextPrimary
            )
        }
    }
}

/** Figma: Restore all / Delete all (nodes 37:299, 37:301), 48 dp outlined pills. */
@Composable
private fun PillButton(label: String, color: Color, modifier: Modifier, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier =
        modifier
            .height(MinTouchTarget)
            .border(1.dp, CalotypeColor.BorderStrong, RoundedCornerShape(CalotypeRadius.R24))
            .clickable(role = Role.Button, onClick = onClick)
    ) { Text(label, style = CalotypeType.Text15Semibold, color = color) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhotoSheet(t: TrashTile, onDismiss: () -> Unit, onRestore: () -> Unit, onDelete: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = CalotypeColor.Surface1,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(t.title, style = CalotypeType.Text15Semibold, color = CalotypeColor.TextPrimary)
            Text("Deleted for good in ${daysLabel(t.daysLeft)}.", style = CalotypeType.Text13Regular, color = CalotypeColor.TextSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                PillButton("Restore", CalotypeColor.TextPrimary, Modifier.weight(1f), onRestore)
                PillButton("Delete for good", CalotypeColor.DangerText, Modifier.weight(1f), onDelete)
            }
        }
    }
}
