// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.redevelop.api

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.codeaiforge.calotype.entities.photo.api.Photo
import com.codeaiforge.calotype.entities.photo.api.PhotoLibrary
import com.codeaiforge.calotype.features.redevelopphoto.api.Added
import com.codeaiforge.calotype.features.redevelopphoto.api.JobStatus
import com.codeaiforge.calotype.features.redevelopphoto.api.Redevelop
import com.codeaiforge.calotype.features.redevelopphoto.api.RedevelopJob
import com.codeaiforge.calotype.features.redevelopphoto.api.Replaced
import com.codeaiforge.calotype.pages.redevelop.ui.Comparison
import com.codeaiforge.calotype.pages.redevelop.ui.JobRow
import com.codeaiforge.calotype.pages.redevelop.ui.RedevelopScreen
import com.codeaiforge.calotype.pages.redevelop.ui.RowStatus
import com.codeaiforge.calotype.shared.gl.decodeImage
import com.codeaiforge.calotype.shared.nativebridge.CalotypeCore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A 40 dp thumbnail at up to xxxhdpi, and a comparison panel, in px. */
private const val THUMB_SIDE = 160
private const val PANEL_SIDE = 720

/** "0.8.0+git.abc1234" → "v0.8.0". */
private fun short(version: String) = "v" + version.substringBefore('+')

/**
 * Screens 12 and 23: re-develops every kept photo that an older pipeline developed, then lets the
 * user use the new versions or keep both, each with Undo. Works offline; jobs continue if the
 * user leaves the screen.
 */
@Composable
fun RedevelopPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val redevelop = remember { Redevelop.get(context) }
    val library = remember { PhotoLibrary(context.applicationContext) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { redevelop.start() } }
    val jobs by redevelop.jobs.collectAsStateWithLifecycle()
    var selected by remember { mutableStateOf<String?>(null) }
    var snackbar by remember { mutableStateOf<String?>(null) }
    var undo by remember { mutableStateOf<(() -> Unit)?>(null) }

    val shown = jobs.find { it.burst.photo == selected } ?: jobs.firstOrNull { it.status is JobStatus.Done } ?: jobs.firstOrNull()
    val current = short(CalotypeCore.version)
    RedevelopScreen(
        rows = jobs.map { row(it, library) },
        comparison = shown?.let { comparison(it, library, current) },
        whatChangedTitle = "What changes in $current",
        whatChanged = CalotypeCore.whatChanged,
        snackbar = snackbar,
        onSelect = { selected = it },
        onUseNew = {
            scope.launch {
                val replaced: Replaced = withContext(Dispatchers.IO) { redevelop.useNewVersions() }
                val n = replaced.count
                snackbar = if (n == 1) "1 photo now uses $current" else "$n photos now use $current"
                undo = { scope.launch { withContext(Dispatchers.IO) { redevelop.undo(replaced) } } }
            }
        },
        onKeepBoth = {
            scope.launch {
                val added: Added = withContext(Dispatchers.IO) { redevelop.keepBoth() }
                val n = added.count
                snackbar = if (n == 1) "1 new version added" else "$n new versions added"
                undo = { scope.launch { withContext(Dispatchers.IO) { redevelop.undo(added) } } }
            }
        },
        onUndo = {
            undo?.invoke()
            snackbar = null
            onBack()
        },
        onSnackbarDone = onBack,
        onBack = onBack
    )
}

private fun row(job: RedevelopJob, library: PhotoLibrary): JobRow {
    val photo = job.photo
    val day = SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(job.burst.keptAt))
    return JobRow(
        key = job.burst.photo,
        title = photo.title,
        detail = "${job.burst.frames} frames kept · $day",
        status =
        when (job.status) {
            JobStatus.Waiting -> RowStatus.Waiting
            JobStatus.Working -> RowStatus.Working
            is JobStatus.Done -> RowStatus.Done
            is JobStatus.Failed -> RowStatus.Failed
        },
        thumbnail = { galleryImage(photo, library, THUMB_SIDE) }
    )
}

@Composable
private fun comparison(job: RedevelopJob, library: PhotoLibrary, current: String): Comparison {
    val new by produceState<ImageBitmap?>(null, job.status) {
        value = (job.status as? JobStatus.Done)?.let { withContext(Dispatchers.IO) { decodeImage(it.jpeg, PANEL_SIDE) } }
    }
    return Comparison(
        oldLabel = "${short(job.burst.pipelineVersion)} · as taken",
        newLabel = "$current · new",
        old = galleryImage(job.photo, library, PANEL_SIDE),
        new = new
    )
}

@Composable
private fun galleryImage(photo: Photo, library: PhotoLibrary, side: Int): ImageBitmap? {
    val context = LocalContext.current
    val image by produceState<ImageBitmap?>(null, photo.name, side) {
        value = withContext(Dispatchers.IO) { library.jpeg(photo)?.let { decodeImage(context, it, side) } }
    }
    return image
}
