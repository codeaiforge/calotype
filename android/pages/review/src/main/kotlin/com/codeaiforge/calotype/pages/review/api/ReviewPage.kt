// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.review.api

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import com.codeaiforge.calotype.entities.photo.api.Photo
import com.codeaiforge.calotype.entities.photo.api.PhotoLibrary
import com.codeaiforge.calotype.entities.processingrecord.api.RecordSummary
import com.codeaiforge.calotype.entities.processingrecord.api.SHOW_RECORD_FLAG
import com.codeaiforge.calotype.features.editinanotherapp.api.EditFlow
import com.codeaiforge.calotype.pages.review.ui.ReviewScreen
import com.codeaiforge.calotype.shared.config.rememberFlag
import com.codeaiforge.calotype.shared.gl.decodeImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Longer side the photos are decoded to for the screen, in px. */
private const val DISPLAY_SIDE = 1600

private data class Loaded(val before: ImageBitmap?, val after: ImageBitmap?, val summary: RecordSummary?)

/** Screen 2: one photo, its single-frame comparison and its record. */
@Composable
fun ReviewPage(photo: Photo, onBack: () -> Unit, onDeleted: () -> Unit) {
    val context = LocalContext.current
    val library = remember { PhotoLibrary(context.applicationContext) }
    var loaded by remember(photo) { mutableStateOf(Loaded(null, null, null)) }
    var message by remember { mutableStateOf<String?>(null) }
    // The photo's gallery entry while it sits in the trash, for Undo.
    var trashed by remember { mutableStateOf<Uri?>(null) }
    // The photo's gallery entry while another app is being chosen to edit it.
    var editing by remember { mutableStateOf<Uri?>(null) }
    val scope = rememberCoroutineScope()
    val showRecord by rememberFlag(SHOW_RECORD_FLAG, true)
    LaunchedEffect(photo) {
        loaded =
            withContext(Dispatchers.IO) {
                Loaded(
                    before = decodeImage(library.before(photo), DISPLAY_SIDE),
                    after = library.jpeg(photo)?.let { decodeImage(context, it, DISPLAY_SIDE) },
                    summary = library.recordJson(photo)?.let(RecordSummary::parse)
                )
            }
    }
    ReviewScreen(
        title = photo.title,
        before = loaded.before,
        after = loaded.after,
        summary = loaded.summary.takeIf { showRecord },
        onBack = onBack,
        onEdit = { scope.launch { editing = withContext(Dispatchers.IO) { library.jpeg(photo) } } },
        onDelete = {
            scope.launch {
                trashed = withContext(Dispatchers.IO) { library.trash(photo) }
                if (trashed == null) message = "The gallery did not allow it. Delete it in the phone's gallery app."
            }
        },
        trashed = trashed != null,
        onUndo = {
            val uri = trashed ?: return@ReviewScreen
            scope.launch {
                if (withContext(Dispatchers.IO) { library.restore(uri) }) trashed = null
            }
        },
        onTrashSettled = onDeleted,
        message = message,
        // Said even with the record hidden: the photo is one frame, not a merge.
        mergeFailed = loaded.summary?.mergeFailed != null
    )
    editing?.let { EditFlow(it, onDone = { editing = null }, onFailed = { m -> message = m }) }
}
