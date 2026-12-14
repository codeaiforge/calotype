// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.viewfinder.ui

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.codeaiforge.calotype.features.capturephoto.api.CapturePhoto
import com.codeaiforge.calotype.features.capturephoto.api.NightCapture
import com.codeaiforge.calotype.features.capturephoto.api.rememberNightCapture
import com.codeaiforge.calotype.shared.camera.CameraController
import com.codeaiforge.calotype.widgets.modestrip.api.ModeStrip
import com.codeaiforge.calotype.widgets.nightcountdown.api.NightCountdown

private const val PHOTO = "Photo"
private const val NIGHT = "Night"
private const val ASSIST = "Assist"

/** The mode strip: Night (#76) only with a gyroscope, which decides its frames. */
internal fun modes(gyroscope: Boolean) = if (gyroscope) listOf(PHOTO, NIGHT, ASSIST) else listOf(PHOTO, ASSIST)

/** The viewfinder's chosen mode and Night's capture, which shares the screen's [CapturePhoto]. */
internal class ViewfinderMode(val night: NightCapture, private val chosen: MutableState<String>) {
    val name: String get() = chosen.value
    val isNight: Boolean get() = name == NIGHT

    /** Night's capture while Night is chosen: the shutter and the volume keys start its shot. */
    val nightShot: NightCapture? get() = night.takeIf { isNight }

    /** Leaving Night stops its shot, keeping the frames taken. */
    fun choose(mode: String) {
        if (isNight && mode != NIGHT) night.stop()
        chosen.value = mode
    }
}

/** The mode, Photo at first; Night's photos develop through [capture] (the processing card follows them). */
@Composable
internal fun rememberViewfinderMode(capture: CapturePhoto, camera: CameraController): ViewfinderMode {
    val night = rememberNightCapture(capture, camera)
    val chosen = rememberSaveable { mutableStateOf(PHOTO) }
    return remember(night, chosen) { ViewfinderMode(night, chosen) }
}

/** The strip: Night once the gyroscope reports (kept while chosen); Assist opens its screen. */
@Composable
internal fun ViewfinderModes(mode: ViewfinderMode, gyroscope: Boolean, onOpenAssist: () -> Unit) {
    ModeStrip(modes(gyroscope || mode.isNight), active = mode.name, onSelect = {
        if (it == ASSIST) onOpenAssist() else mode.choose(it)
    })
}

/** Over the preview: Night's countdown (Figma screen 3), else [otherwise]. */
@Composable
internal fun BoxScope.ModeOverlay(mode: ViewfinderMode, otherwise: @Composable BoxScope.() -> Unit) {
    if (mode.isNight) {
        val state by mode.night.state.collectAsStateWithLifecycle()
        NightCountdown(state, onStop = mode.night::stop)
    } else {
        otherwise()
    }
}
