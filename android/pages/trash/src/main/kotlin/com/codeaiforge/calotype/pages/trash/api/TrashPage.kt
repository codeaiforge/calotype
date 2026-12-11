// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.trash.api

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
import com.codeaiforge.calotype.entities.photo.api.PhotoLibrary
import com.codeaiforge.calotype.entities.photo.api.TrashedPhoto
import com.codeaiforge.calotype.pages.trash.ui.TrashActions
import com.codeaiforge.calotype.pages.trash.ui.TrashScreen
import com.codeaiforge.calotype.pages.trash.ui.TrashTile
import com.codeaiforge.calotype.shared.gl.decodeImage
import kotlin.math.ceil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A 126 dp tile at up to xxxhdpi, in px. */
private const val TILE_SIDE = 504
private const val MS_PER_DAY = 86_400_000.0

/** Days until the system deletes [t] for good; at least 1 until it does. */
internal fun daysLeft(t: TrashedPhoto, now: Long = System.currentTimeMillis()): Int =
    ceil((t.expiresAtMs - now) / MS_PER_DAY).toInt().coerceAtLeast(1)

/** Screen 27: this app's photos in the system trash. */
@Composable
fun TrashPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val library = remember { PhotoLibrary(context.applicationContext) }
    val kept = remember { KeptBursts.of(context.filesDir) }
    var trashed by remember { mutableStateOf<List<TrashedPhoto>>(emptyList()) }
    var refresh by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(refresh) {
        trashed =
            withContext(Dispatchers.IO) {
                // Photos the system already deleted leave no record or kept frames behind.
                library.sweep().forEach { kept.delete(it.name) }
                library.trashed()
            }
    }
    fun act(block: suspend () -> Unit) = scope.launch {
        withContext(Dispatchers.IO) { block() }
        refresh++
    }
    fun forGood(t: TrashedPhoto) {
        if (library.deleteForGood(t)) kept.delete(t.photo.name)
    }
    val byKey = trashed.associateBy { it.photo.name }
    val tiles =
        trashed.map { t ->
            TrashTile(t.photo.name, t.photo.title, daysLeft(t)) {
                val image by produceState<ImageBitmap?>(null, t.uri) {
                    value = withContext(Dispatchers.IO) { decodeImage(context, t.uri, TILE_SIDE) }
                }
                image
            }
        }
    TrashScreen(
        tiles,
        TrashActions(
            onBack = onBack,
            onRestore = { k -> byKey[k]?.let { t -> act { library.restore(t.uri) } } },
            onDeleteForGood = { k -> byKey[k]?.let { t -> act { forGood(t) } } },
            onRestoreAll = { act { trashed.forEach { library.restore(it.uri) } } },
            onDeleteAll = { act { trashed.forEach(::forGood) } }
        )
    )
}
