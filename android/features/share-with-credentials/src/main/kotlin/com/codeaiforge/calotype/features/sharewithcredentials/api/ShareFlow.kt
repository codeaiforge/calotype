// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.sharewithcredentials.api

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.codeaiforge.calotype.entities.consent.api.LocationInPhotos
import com.codeaiforge.calotype.entities.photo.api.Photo
import com.codeaiforge.calotype.shared.ui.components.CalotypeSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What to tell the user when no copy could be made or nothing can receive it. */
const val SHARE_FAILED = "The copy could not be made. Try JPEG, or share without RAW."

/**
 * Share (screen 29) for [photo]: the options sheet, then the system share sheet with the copy.
 * Opens once it knows whether raw frames are kept and whether the photo has a place. [onDone] closes it; [onFailed] says why not.
 */
@Composable
fun ShareFlow(photo: Photo, onDone: () -> Unit, onFailed: (String) -> Unit) {
    val context = LocalContext.current
    val sharer = remember { SharePhoto(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var choices by remember(photo) { mutableStateOf<ShareChoices?>(null) }
    var busy by remember(photo) { mutableStateOf(false) }
    LaunchedEffect(photo) {
        val options = ShareOptions(removeLocation = LocationInPhotos.removeOnShare(context))
        choices = withContext(Dispatchers.IO) { ShareChoices(options, sharer.rawBytes(photo), sharer.hasLocation(photo)) }
    }
    val shown = choices ?: return
    CalotypeSheet(onClose = onDone) {
        ShareOptionsSheet(
            shown,
            onOptions = { choices = ShareChoices(it, shown.rawBytes, shown.hasLocation) },
            onCancel = onDone,
            onShare = share@{
                if (busy) return@share
                busy = true
                val options = shown.options.copy(includeRaw = shown.options.includeRaw && shown.rawBytes != null)
                scope.launch {
                    val copies = withContext(Dispatchers.IO) { sharer.prepare(photo, options) }
                    onDone()
                    if (copies == null || !sendToShareSheet(context, copies.uris, copies.mimeType)) onFailed(SHARE_FAILED)
                }
            }
        )
    }
}
