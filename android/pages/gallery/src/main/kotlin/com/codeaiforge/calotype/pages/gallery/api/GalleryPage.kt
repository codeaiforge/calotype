// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.gallery.api

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import com.codeaiforge.calotype.entities.photo.api.Photo
import com.codeaiforge.calotype.entities.photo.api.PhotoLibrary
import com.codeaiforge.calotype.pages.gallery.ui.GalleryScreen
import com.codeaiforge.calotype.pages.gallery.ui.Tile
import com.codeaiforge.calotype.shared.gl.decodeImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A 126 dp tile at up to xxxhdpi, in px. */
private const val TILE_SIDE = 504

/** Screen 8: every photo Calotype took that is still in the gallery. */
@Composable
fun GalleryPage(onBack: () -> Unit, onOpenPhoto: (Photo) -> Unit) {
    val context = LocalContext.current
    val library = remember { PhotoLibrary(context.applicationContext) }
    var photos by remember { mutableStateOf<List<Pair<Photo, Uri>>>(emptyList()) }
    LaunchedEffect(Unit) {
        // Photos deleted in another app have no gallery entry any more: leave them out.
        photos = withContext(Dispatchers.IO) { library.photos().mapNotNull { p -> library.jpeg(p)?.let { p to it } } }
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
    GalleryScreen(tiles, onBack = onBack, onOpen = { onOpenPhoto(Photo(it)) })
}
