// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.gallery.api

import android.content.Context
import android.net.Uri
import android.text.format.Formatter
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
import com.codeaiforge.calotype.pages.gallery.ui.KeptSummary
import com.codeaiforge.calotype.pages.gallery.ui.Tile
import com.codeaiforge.calotype.shared.gl.decodeImage
import com.codeaiforge.calotype.shared.nativebridge.CalotypeCore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A 126 dp tile at up to xxxhdpi, in px. */
private const val TILE_SIDE = 504

/** Screen 8: every photo Calotype took that is still in the gallery. */
@Composable
fun GalleryPage(onBack: () -> Unit, onOpenPhoto: (Photo) -> Unit, onRedevelop: () -> Unit = {}) {
    val context = LocalContext.current
    val library = remember { PhotoLibrary(context.applicationContext) }
    var photos by remember { mutableStateOf<List<Pair<Photo, Uri>>>(emptyList()) }
    var kept by remember { mutableStateOf<KeptSummary?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(refresh) {
        // Photos deleted in another app have no gallery entry any more: leave them out.
        photos = withContext(Dispatchers.IO) { library.photos().mapNotNull { p -> library.jpeg(p)?.let { p to it } } }
        kept = withContext(Dispatchers.IO) { keptSummary(context) }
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
        }
    )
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
