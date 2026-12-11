// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.editinanotherapp.api

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.codeaiforge.calotype.shared.ui.components.CalotypeSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What to tell the user when the chosen app would not open the photo. */
const val EDIT_FAILED = "That app could not open the photo. Try another one."

/**
 * Edit in another app (screen 39) for the gallery photo at [uri]: the sheet of editors, then the
 * chosen app. [onDone] closes it; [onFailed] says why the app did not open.
 */
@Composable
fun EditFlow(uri: Uri, onDone: () -> Unit, onFailed: (String) -> Unit) {
    val context = LocalContext.current
    var apps by remember(uri) { mutableStateOf<List<EditorApp>?>(null) }
    LaunchedEffect(uri) { apps = withContext(Dispatchers.IO) { photoEditors(context, uri) } }
    val shown = apps ?: return
    CalotypeSheet(onClose = onDone) {
        EditInAnotherAppSheet(
            shown,
            onPick = { app ->
                onDone()
                if (!openInEditor(context, uri, app)) onFailed(EDIT_FAILED)
            },
            onCancel = onDone
        )
    }
}
