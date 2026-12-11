// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.gallery.api

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import com.codeaiforge.calotype.entities.burst.api.KeptBursts
import com.codeaiforge.calotype.entities.photo.api.Photo
import com.codeaiforge.calotype.entities.photo.api.PhotoLibrary
import com.codeaiforge.calotype.features.redevelopphoto.api.Redevelop
import com.codeaiforge.calotype.pages.gallery.ui.GalleryScreen
import com.codeaiforge.calotype.pages.gallery.ui.GallerySelection
import com.codeaiforge.calotype.pages.gallery.ui.KeptSummary
import com.codeaiforge.calotype.pages.gallery.ui.SelectionActions
import com.codeaiforge.calotype.pages.gallery.ui.Tile
import com.codeaiforge.calotype.pages.gallery.ui.TrashEntry
import com.codeaiforge.calotype.pages.gallery.ui.UndoNotice
import com.codeaiforge.calotype.shared.gl.decodeImage
import com.codeaiforge.calotype.shared.nativebridge.CalotypeCore
import com.codeaiforge.calotype.shared.ui.components.CalotypeDialog
import com.codeaiforge.calotype.shared.ui.components.DialogTone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A 126 dp tile at up to xxxhdpi, in px. */
private const val TILE_SIDE = 504

/** Screen 8: every photo Calotype took that is still in the gallery. */
@Composable
fun GalleryPage(onBack: () -> Unit, onOpenPhoto: (Photo) -> Unit, onRedevelop: () -> Unit = {}, onOpenTrash: () -> Unit = {}) {
    val context = LocalContext.current
    val library = remember { PhotoLibrary(context.applicationContext) }
    var photos by remember { mutableStateOf<List<Pair<Photo, Uri>>>(emptyList()) }
    var kept by remember { mutableStateOf<KeptSummary?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var keptNames by remember { mutableStateOf(setOf<String>()) }
    var trashCount by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(refresh) {
        // Photos deleted in another app have no gallery entry any more: leave them out.
        photos = withContext(Dispatchers.IO) { library.photos().mapNotNull { p -> library.jpeg(p)?.let { p to it } } }
        kept = withContext(Dispatchers.IO) { keptSummary(context) }
        keptNames = withContext(Dispatchers.IO) { KeptBursts.of(context.filesDir).all().map { it.photo }.toSet() }
        trashCount = withContext(Dispatchers.IO) { library.trashed().size }
    }
    val tiles =
        photos.map { (photo, uri) ->
            Tile(photo.name, "Photo, ${photo.title}") {
                val image by produceState<ImageBitmap?>(null, uri) {
                    value =
                        withContext(Dispatchers.IO) { decodeImage(context, uri, TILE_SIDE) }
                }
                image
            }
        }
    val sel = rememberSelection(photos, keptNames, library) { refresh++ }
    GalleryScreen(
        tiles,
        onBack = onBack,
        onOpen = { onOpenPhoto(Photo(it)) },
        kept = kept,
        onRedevelop = onRedevelop,
        onFreeKept = {
            scope.launch {
                withContext(Dispatchers.IO) { KeptBursts.of(context.filesDir).deleteAll() }
                refresh++
            }
        },
        selection = sel.selection,
        undo = sel.undo,
        trash = TrashEntry(trashCount, onOpenTrash)
    )
    sel.dialog()
}

/** Screen 26's selection: which photos, Share / Free raw frames / Delete, Undo and the dialog. */
private class SelectionState(val selection: GallerySelection, val undo: UndoNotice?, val dialog: @Composable () -> Unit)

@Composable
private fun rememberSelection(
    photos: List<Pair<Photo, Uri>>,
    keptNames: Set<String>,
    library: PhotoLibrary,
    refresh: () -> Unit
): SelectionState {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf(setOf<String>()) }
    // Gallery entries of the last deletion, for Undo.
    var trashed by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var confirmFree by remember { mutableStateOf(false) }
    BackHandler(enabled = selected.isNotEmpty()) { selected = emptySet() }
    val uris = photos.toMap()
    val selection =
        GallerySelection(
            keys = selected,
            keptSelected = selected.count { it in keptNames },
            onToggle = { k -> selected = if (k in selected) selected - k else selected + k },
            onAll = { selected = photos.map { it.first.name }.toSet() },
            onClose = { selected = emptySet() },
            actions =
            SelectionActions(
                onShare = { shareAll(context, selected.mapNotNull { uris[Photo(it)] }) },
                onFreeKept = { confirmFree = true },
                onDelete = {
                    val chosen = selected.map(::Photo)
                    scope.launch {
                        trashed = withContext(Dispatchers.IO) { chosen.mapNotNull { library.trash(it) } }
                        selected = emptySet()
                        refresh()
                    }
                }
            )
        )
    val undo =
        trashed.takeIf { it.isNotEmpty() }?.let { t ->
            UndoNotice(
                message = if (t.size == 1) "Photo moved to trash" else "${t.size} photos moved to trash",
                onUndo = {
                    scope.launch {
                        withContext(Dispatchers.IO) { t.forEach { library.restore(it) } }
                        trashed = emptyList()
                        refresh()
                    }
                },
                onTimeout = { trashed = emptyList() }
            )
        }
    return SelectionState(selection, undo) {
        if (confirmFree) {
            FreeKeptDialog(selected.filter { it in keptNames }, onDismiss = { confirmFree = false }) { names ->
                confirmFree = false
                scope.launch {
                    withContext(Dispatchers.IO) { names.forEach { KeptBursts.of(context.filesDir).delete(it) } }
                    refresh()
                }
            }
        }
    }
}

/** Freeing kept raw frames is irreversible, so a dialog (Figma confirmation rule, as screen 21). */
@Composable
private fun FreeKeptDialog(names: List<String>, onDismiss: () -> Unit, onConfirm: (List<String>) -> Unit) {
    CalotypeDialog(
        title = "Delete their kept raw frames?",
        body = "${if (names.size == 1) "This photo" else "These ${names.size} photos"} can no longer be re-developed. " +
            "The finished photos stay. This can\u2019t be undone.",
        confirmLabel = "Delete frames",
        tone = DialogTone.Destructive,
        onConfirm = { onConfirm(names) },
        onDismiss = onDismiss
    )
}

/** Shares [uris] in one go; each JPEG carries its Content Credentials. */
private fun shareAll(context: Context, uris: List<Uri>) {
    if (uris.isEmpty()) return
    val send =
        Intent(Intent.ACTION_SEND_MULTIPLE)
            .setType("image/jpeg")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, if (uris.size == 1) "Share photo" else "Share ${uris.size} photos"))
}

/** Kept bursts for the banner and footer; null when nothing is kept. Blocking (file reads). */
private fun keptSummary(context: Context): KeptSummary? {
    val all = KeptBursts.of(context.filesDir).all()
    if (all.isEmpty()) return null
    return KeptSummary(
        redevelopable = Redevelop.get(context).candidates().size,
        // The first point of what changed, short enough for the banner.
        whatChanged = "The new version: " + CalotypeCore.whatChanged.substringBefore(" · ").replaceFirstChar { it.lowercase() } + ".",
        size = Formatter.formatShortFileSize(context, all.sumOf { it.bytes }),
        photos = all.size
    )
}
