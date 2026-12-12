// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.viewfinder.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.codeaiforge.calotype.entities.camerasession.api.PhotoAspect
import com.codeaiforge.calotype.entities.camerasession.api.SelfTimer
import com.codeaiforge.calotype.entities.camerasession.api.photoAspect
import com.codeaiforge.calotype.entities.camerasession.api.selfTimer
import com.codeaiforge.calotype.entities.camerasession.api.setPhotoAspect
import com.codeaiforge.calotype.entities.camerasession.api.setSelfTimer
import com.codeaiforge.calotype.shared.camera.SensorResolution
import com.codeaiforge.calotype.shared.ui.components.CalotypeSheet

/** The photo options (Figma screen 33) as screen state; each choice is written through to preferences. */
@Stable
internal class PhotoChoices(private val context: Context) {
    var aspect by mutableStateOf(photoAspect(context))
        private set
    var timer by mutableStateOf(selfTimer(context))
        private set

    /** Whether the options sheet is open. */
    var open by mutableStateOf(false)

    fun choose(choice: PhotoAspect) {
        aspect = choice
        setPhotoAspect(context, choice)
    }

    fun choose(choice: SelfTimer) {
        timer = choice
        setSelfTimer(context, choice)
    }
}

@Composable
internal fun rememberPhotoChoices(): PhotoChoices {
    val context = LocalContext.current.applicationContext
    return remember { PhotoChoices(context) }
}

/** The options sheet for camera [cameraId] while [choices] is open; "All settings ›" goes on to Settings. */
@Composable
internal fun PhotoOptions(choices: PhotoChoices, cameraId: String?, onOpenSettings: () -> Unit) {
    if (!choices.open) return
    val context = LocalContext.current
    val resolution = remember(cameraId) { cameraId?.let { SensorResolution.of(context, it) } }
    CalotypeSheet(onClose = { choices.open = false }) {
        PhotoOptionsSheet(choices.aspect, choices::choose, choices.timer, choices::choose, resolution) {
            choices.open = false
            onOpenSettings()
        }
    }
}
