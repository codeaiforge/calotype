// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.editinanotherapp.api

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap

/** Icons are drawn at 32 dp; this many px is sharp up to xxxhdpi. */
private const val ICON_PX = 128

/** An app that edits photos, as the system lists it; [icon] is null when it gave none. */
class EditorApp(val label: String, val icon: ImageBitmap?, val component: ComponentName?)

/**
 * The photo at [uri] for another app to edit. Read access only: the other app saves an edited
 * copy, and the original and its record stay as they are (Figma screen 39).
 */
private fun editIntent(uri: Uri): Intent =
    Intent(Intent.ACTION_EDIT).setDataAndType(uri, "image/jpeg").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

/** The apps that accept ACTION_EDIT for the photo at [uri], by name. Blocking (package manager). */
fun photoEditors(context: Context, uri: Uri): List<EditorApp> {
    val pm = context.packageManager
    return pm.queryIntentActivities(editIntent(uri), PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
        .filter { it.activityInfo.packageName != context.packageName }
        .map { info ->
            EditorApp(
                label = info.loadLabel(pm).toString(),
                icon = runCatching { info.loadIcon(pm).toBitmap(ICON_PX, ICON_PX).asImageBitmap() }.getOrNull(),
                component = ComponentName(info.activityInfo.packageName, info.activityInfo.name)
            )
        }
        .sortedBy { it.label.lowercase() }
}

/**
 * Hands the photo at [uri] to [app], or to the system's app chooser when [app] is null ("Choose
 * another app…"). False when no app could open it.
 */
fun openInEditor(context: Context, uri: Uri, app: EditorApp?): Boolean {
    val edit = editIntent(uri)
    val intent = app?.component?.let { edit.setComponent(it) } ?: Intent.createChooser(edit, "Edit in another app")
    return try {
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
