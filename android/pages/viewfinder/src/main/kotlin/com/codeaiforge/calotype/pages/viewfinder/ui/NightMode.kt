// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.viewfinder.ui

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.codeaiforge.calotype.entities.processingrecord.api.CaptureMode
import com.codeaiforge.calotype.features.capturephoto.api.CapturePhoto
import com.codeaiforge.calotype.features.capturephoto.api.NightCapture
import com.codeaiforge.calotype.features.capturephoto.api.rememberNightCapture
import com.codeaiforge.calotype.shared.camera.CameraController
import com.codeaiforge.calotype.widgets.modestrip.api.ModeStrip
import com.codeaiforge.calotype.widgets.nightcountdown.api.NightCountdown

private const val PHOTO = "Photo"
private const val NIGHT = "Night"
private const val PORTRAIT = "Portrait"
private const val ASSIST = "Assist"

/** The lens switcher's height and its 12 dp from the preview's bottom. */
private val LENS_SWITCHER_SPACE = 64.dp

/**
 * The mode strip: Night (#76) only with a gyroscope, which decides its frames, and on the back
 * camera; Portrait (#78) on both cameras.
 */
internal fun modes(gyroscope: Boolean, back: Boolean = true) =
    if (gyroscope && back) listOf(PHOTO, NIGHT, PORTRAIT, ASSIST) else listOf(PHOTO, PORTRAIT, ASSIST)

/**
 * True from the first gyroscope reading on: the steadiness reading drops out between samples and
 * frames, and the strip must not lose Night (and shift its modes) each time it does.
 */
@Composable
internal fun rememberGyroscopeSeen(reports: Boolean): Boolean {
    var seen by remember { mutableStateOf(false) }
    LaunchedEffect(reports) { if (reports) seen = true }
    return seen
}

/** The viewfinder's chosen mode and Night's capture, which shares the screen's [CapturePhoto]. */
internal class ViewfinderMode(val night: NightCapture, private val chosen: MutableState<String>) {
    val name: String get() = chosen.value
    val isNight: Boolean get() = name == NIGHT
    val isPortrait: Boolean get() = name == PORTRAIT

    /** What the photo's record names as its capture mode: Portrait's, else Photo's (Night names its own). */
    val captureMode: CaptureMode get() = captureModeOf(name)

    /** Night's capture while Night is chosen: the shutter and the volume keys start its shot. */
    val nightShot: NightCapture? get() = night.takeIf { isNight }

    /** Leaving Night stops its shot, keeping the frames taken. */
    fun choose(mode: String) {
        if (isNight && mode != NIGHT) night.stop()
        chosen.value = mode
    }
}

/** The record's capture mode for the viewfinder mode [name]: Portrait names its own, the others are Photo's. */
internal fun captureModeOf(name: String) = if (name == PORTRAIT) CaptureMode.Portrait else CaptureMode.Photo

/** The chosen mode's name, Photo at first; the screen's capture is made for it (its record names the mode). */
@Composable
internal fun rememberChosenMode(): MutableState<String> = rememberSaveable { mutableStateOf(PHOTO) }

/** The mode [chosen]; Night's photos develop through [capture] (the processing card follows them). */
@Composable
internal fun rememberViewfinderMode(capture: CapturePhoto, camera: CameraController, chosen: MutableState<String>): ViewfinderMode {
    val night = rememberNightCapture(capture, camera, active = chosen.value == NIGHT)
    return remember(night, chosen) { ViewfinderMode(night, chosen) }
}

/**
 * The strip: Night once the gyroscope has reported, on the back camera only
 * (flipping to the front leaves Night); Portrait stays on both cameras; Assist opens its screen.
 */
@Composable
internal fun ViewfinderModes(mode: ViewfinderMode, gyroscope: Boolean, back: Boolean, onOpenAssist: () -> Unit) {
    LaunchedEffect(back) { if (!back && mode.isNight) mode.choose(PHOTO) }
    ModeStrip(modes(rememberGyroscopeSeen(gyroscope), back), active = mode.name, onSelect = {
        if (it == ASSIST) onOpenAssist() else mode.choose(it)
    })
}

/** Over the preview: Night's countdown (Figma screen 3), else [otherwise]. */
@Composable
internal fun BoxScope.ModeOverlay(mode: ViewfinderMode, otherwise: @Composable BoxScope.() -> Unit) {
    if (mode.isNight) {
        val state by mode.night.state.collectAsStateWithLifecycle()
        // Above the lens switcher, which stays (Figma 1: 12 dp from the preview's bottom).
        NightCountdown(state, onStop = mode.night::stop, modifier = Modifier.padding(bottom = LENS_SWITCHER_SPACE))
    } else {
        otherwise()
    }
}
