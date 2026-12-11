// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.gallery.api

import android.content.Context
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
import com.codeaiforge.calotype.entities.burst.api.pruneKept
import com.codeaiforge.calotype.entities.photo.api.Photo
import com.codeaiforge.calotype.entities.photo.api.PhotoLibrary
import com.codeaiforge.calotype.entities.processingrecord.api.CaptureMode
import com.codeaiforge.calotype.features.redevelopphoto.api.Redevelop
import com.codeaiforge.calotype.features.sharewithcredentials.api.SharePhoto
import com.codeaiforge.calotype.features.sharewithcredentials.api.sendToShareSheet
import com.codeaiforge.calotype.pages.gallery.ui.GalleryFilters
import com.codeaiforge.calotype.pages.gallery.ui.GalleryScreen
import com.codeaiforge.calotype.pages.gallery.ui.GallerySelection
import com.codeaiforge.calotype.pages.gallery.ui.KeptSummary
import com.codeaiforge.calotype.pages.gallery.ui.PhotoKind
import com.codeaiforge.calotype.pages.gallery.ui.SelectionActions
import com.codeaiforge.calotype.pages.gallery.ui.Tile
import com.codeaiforge.calotype.pages.gallery.ui.TrashEntry
import com.codeaiforge.calotype.pages.gallery.ui.UndoNotice
import com.codeaiforge.calotype.pages.gallery.ui.photoKinds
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
fun GalleryPage(
    onBack: () -> Unit,
    onOpenPhoto: (Photo) -> Unit,
    onRedevelop: () -> Unit = {},
    onOpenTrash: () -> Unit = {},
    onOpenStorage: () -> Unit = {}
) {
    val context = LocalContext.current
    val library = remember { PhotoLibrary(context.applicationContext) }
    var shelf by remember { mutableStateOf(Shelf.EMPTY) }
    var refresh by remember { mutableIntStateOf(0) }
    var filter by remember { mutableStateOf<PhotoKind?>(null) }
    LaunchedEffect(refresh) {
        shelf =
            withContext(Dispatchers.IO) {
                // Raw frames past the chosen keep period go before anything is counted (ADR-0011).
                pruneKept(context)
                Shelf.load(context, library)
            }
    }
    // A filter whose photos are all gone falls back to All.
    val kinds = PhotoKind.entries.filter { k -> shelf.kinds.values.any { k in it } }
    val active = filter?.takeIf { it in kinds }
    val photos = if (active == null) shelf.photos else shelf.photos.filter { (p, _) -> active in shelf.kinds[p.name].orEmpty() }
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
    val sel = rememberSelection(photos, shelf.keptNames, library) { refresh++ }
    GalleryScreen(
        tiles,
        onBack = onBack,
        onOpen = { onOpenPhoto(Photo(it)) },
        kept = shelf.kept,
        onRedevelop = onRedevelop,
        onManageKept = onOpenStorage,
        selection = sel.selection,
        undo = sel.undo,
        trash = TrashEntry(shelf.trashCount, onOpenTrash),
        filters = GalleryFilters(kinds, active) { filter = it }
    )
    sel.dialog()
}

/** What the page shows, read off the main thread. */
private class Shelf(
    /** Photos with their gallery entry; those deleted in another app are left out. */
    val photos: List<Pair<Photo, Uri>>,
    /** Photos whose RAW frames are kept. */
    val keptNames: Set<String>,
    /** Each photo's kinds, by name, for the filters. */
    val kinds: Map<String, Set<PhotoKind>>,
    val kept: KeptSummary?,
    val trashCount: Int
) {
    companion object {
        val EMPTY = Shelf(emptyList(), emptySet(), emptyMap(), null, 0)

        /** Blocking: gallery queries and small record files. */
        fun load(context: Context, library: PhotoLibrary): Shelf {
            val photos = library.photos().mapNotNull { p -> library.jpeg(p)?.let { p to it } }
            val keptNames = KeptBursts.of(context.filesDir).all().map { it.photo }.toSet()
            val kinds =
                photos.associate { (p, _) ->
                    val mode = library.recordJson(p)?.let(CaptureMode::of) ?: CaptureMode.Photo
                    p.name to photoKinds(mode, rawKept = p.name in keptNames)
                }
            return Shelf(photos, keptNames, kinds, keptSummary(context), library.trashed().size)
        }
    }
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
                onShare = { scope.launch { share(context, selected.mapNotNull { n -> uris[Photo(n)]?.let { Photo(n) to it } }) } },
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

/** Shares the chosen photos; those with a place go as copies without it when "Remove place when sharing" is on. */
private suspend fun share(context: Context, chosen: List<Pair<Photo, Uri>>) {
    val shared = withContext(Dispatchers.IO) { SharePhoto(context.applicationContext).withoutPlaces(chosen) }.orEmpty()
    sendToShareSheet(context, shared, title = if (shared.size == 1) "Share photo" else "Share ${shared.size} photos")
}
