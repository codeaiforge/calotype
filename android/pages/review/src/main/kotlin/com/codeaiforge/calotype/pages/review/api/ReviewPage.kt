// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.review.api

import android.text.format.DateUtils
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
import com.codeaiforge.calotype.pages.review.ui.ReviewScreen
import com.codeaiforge.calotype.shared.gl.decodeImage
import java.text.SimpleDateFormat
import java.util.Locale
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
    val scope = rememberCoroutineScope()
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
        title = title(photo),
        before = loaded.before,
        after = loaded.after,
        summary = loaded.summary,
        onBack = onBack,
        onDelete = {
            scope.launch {
                if (withContext(Dispatchers.IO) { library.delete(photo) }) {
                    onDeleted()
                } else {
                    message = "The gallery did not allow it. Delete it in the phone's gallery app."
                }
            }
        },
        message = message
    )
}

/** "Today, 21:52", "Yesterday, 21:52" or "8 Dec, 21:52". */
private fun title(photo: Photo): String {
    val at = photo.takenAt ?: return photo.name
    val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(at)
    val day =
        when {
            DateUtils.isToday(at.time) -> "Today"
            DateUtils.isToday(at.time + DateUtils.DAY_IN_MILLIS) -> "Yesterday"
            else -> SimpleDateFormat("d MMM", Locale.getDefault()).format(at)
        }
    return "$day, $time"
}
