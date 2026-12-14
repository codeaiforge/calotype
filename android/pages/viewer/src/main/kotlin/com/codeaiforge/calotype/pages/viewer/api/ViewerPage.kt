// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.viewer.api

import android.net.Uri
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import com.codeaiforge.calotype.entities.photo.api.Photo
import com.codeaiforge.calotype.entities.photo.api.PhotoLibrary
import com.codeaiforge.calotype.entities.processingrecord.api.RecordSummary
import com.codeaiforge.calotype.features.editinanotherapp.api.EditFlow
import com.codeaiforge.calotype.features.sharewithcredentials.api.ShareFlow
import com.codeaiforge.calotype.pages.viewer.ui.ViewerActions
import com.codeaiforge.calotype.pages.viewer.ui.ViewerBars
import com.codeaiforge.calotype.pages.viewer.ui.ViewerScreen
import com.codeaiforge.calotype.pages.viewer.ui.ZoomablePhoto
import com.codeaiforge.calotype.shared.gl.decodeImage
import com.codeaiforge.calotype.shared.gl.imageSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Shown fitted at most this long on its longer side; 100 % loads the full photo. */
private const val DISPLAY_SIDE = 2048

/** One photo as the viewer shows it. */
private class Shown(val image: ImageBitmap?, val size: IntSize?, val summary: RecordSummary?)

/**
 * Screen 25: [photo] full screen, swiping to the others in the gallery (newest first). Before and
 * after opens [onCompare] (screen 2); [onDeleted] when a deletion was not undone.
 */
@Composable
fun ViewerPage(photo: Photo, onBack: () -> Unit, onCompare: (Photo) -> Unit, onDeleted: () -> Unit) {
    val context = LocalContext.current
    val library = remember { PhotoLibrary(context.applicationContext) }
    var photos by remember { mutableStateOf(listOf(photo)) }
    LaunchedEffect(Unit) {
        // Only photos still in the gallery: not deleted, not in the trash.
        photos = withContext(Dispatchers.IO) { library.photos().sortedByDescending { it.name }.filter { library.jpeg(it) != null } }
            .ifEmpty { listOf(photo) }
    }
    val pager = rememberPagerState(initialPage = 0) { photos.size }
    LaunchedEffect(photos) { photos.indexOf(photo).takeIf { it >= 0 }?.let { pager.scrollToPage(it) } }
    val current = photos.getOrElse(pager.currentPage) { photo }
    var zoom by remember { mutableStateOf<Int?>(null) }
    var trashed by remember { mutableStateOf<Uri?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    var summaries by remember { mutableStateOf(mapOf<Photo, RecordSummary?>()) }
    var sharing by remember { mutableStateOf<Photo?>(null) }
    var editing by remember { mutableStateOf<Uri?>(null) }

    ViewerScreen(
        bars = ViewerBars(current.title, summaries[current], pager.currentPage, photos.size, zoom),
        actions =
        ViewerActions(
            onBack = onBack,
            onCompare = { onCompare(current) },
            onShare = { sharing = current },
            onEdit = { scope.launch { editing = withContext(Dispatchers.IO) { library.jpeg(current) } } },
            onDelete = {
                scope.launch {
                    trashed = withContext(Dispatchers.IO) { library.trash(current) }
                    if (trashed == null) message = "The gallery did not allow it. Delete it in the phone's gallery app."
                }
            },
            onUndo = {
                trashed?.let { uri -> scope.launch { if (withContext(Dispatchers.IO) { library.restore(uri) }) trashed = null } }
            },
            onTrashSettled = onDeleted
        ),
        trashed = trashed != null,
        message = message
    ) {
        HorizontalPager(pager, userScrollEnabled = zoom == null, beyondViewportPageCount = 0) { page ->
            PhotoPage(photos[page], library, onSummary = { p, sm -> summaries = summaries + (p to sm) }) {
                if (page ==
                    pager.currentPage
                ) {
                    zoom = it
                }
            }
        }
    }
    sharing?.let { ShareFlow(it, onDone = { sharing = null }, onFailed = { m -> message = m }) }
    editing?.let { EditFlow(it, onDone = { editing = null }, onFailed = { m -> message = m }) }
}

/** One photo of the pager: fitted at [DISPLAY_SIDE], the full photo once zoomed past it. */
@Composable
private fun PhotoPage(p: Photo, library: PhotoLibrary, onSummary: (Photo, RecordSummary?) -> Unit, onZoom: (Int?) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var shown by remember(p) { mutableStateOf(Shown(null, null, null)) }
    var full by remember(p) { mutableStateOf<ImageBitmap?>(null) }
    // One full-size decode per photo: the zoom asks on every step past the fitted image.
    var fullLoading by remember(p) { mutableStateOf(false) }
    LaunchedEffect(p) {
        shown =
            withContext(Dispatchers.IO) {
                val uri = library.jpeg(p)
                Shown(
                    uri?.let { decodeImage(context, it, DISPLAY_SIDE) },
                    uri?.let { imageSize(context, it) },
                    library.recordJson(p)?.let(RecordSummary::parse)
                )
            }
        onSummary(p, shown.summary)
    }
    ZoomablePhoto(
        image = full ?: shown.image,
        fullSize = shown.size,
        description = "Photo, ${p.title}",
        onZoom = onZoom,
        onNeedsFull = {
            val size = shown.size
            if (full == null && !fullLoading && size != null) {
                fullLoading = true
                scope.launch {
                    // Uploaded to the GPU off the main thread, so the swap does not stall the pinch.
                    full =
                        withContext(Dispatchers.IO) {
                            library.jpeg(p)?.let { decodeImage(context, it, maxOf(size.width, size.height)) }?.also { it.prepareToDraw() }
                        }
                }
            }
        }
    )
}
