// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.assist.api

import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.Surface
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.codeaiforge.calotype.entities.photo.api.Photo
import com.codeaiforge.calotype.entities.processingrecord.api.CaptureMode
import com.codeaiforge.calotype.features.capturephoto.api.CapturePhoto
import com.codeaiforge.calotype.features.capturephoto.api.CaptureStatus
import com.codeaiforge.calotype.features.capturephoto.api.rememberCapturePhoto
import com.codeaiforge.calotype.features.describescene.api.AssistSettings
import com.codeaiforge.calotype.features.describescene.api.DescribeScene
import com.codeaiforge.calotype.features.describescene.api.Direction
import com.codeaiforge.calotype.features.describescene.api.Guidance
import com.codeaiforge.calotype.features.describescene.api.SeenFace
import com.codeaiforge.calotype.features.describescene.api.guide
import com.codeaiforge.calotype.pages.assist.ui.AssistScreen
import com.codeaiforge.calotype.pages.assist.ui.AssistState
import com.codeaiforge.calotype.pages.assist.ui.Cue
import com.codeaiforge.calotype.pages.assist.ui.FaceFrame
import com.codeaiforge.calotype.shared.a11y.Speech
import com.codeaiforge.calotype.shared.camera.CameraController
import com.codeaiforge.calotype.shared.camera.CameraState
import com.codeaiforge.calotype.shared.config.rememberFlag
import com.codeaiforge.calotype.shared.gl.OverlayFlags
import com.codeaiforge.calotype.shared.gl.ViewfinderSurface
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Guidance is spoken at most this often, so a face near a threshold does not chatter. */
private const val SPEAK_GAP_MS = 2_000L

/** "Hold still" must last this long before auto-shoot fires. */
private const val STEADY_MS = 1_200L

/** A spoken description stays on the card this long before live guidance returns. */
private const val DESCRIPTION_MS = 8_000L

private const val HALF_TURN = 180

/**
 * Figma screen 5, Assist: spoken, vibrated guidance toward a centred face from the live view,
 * "Describe scene", and auto-shoot. Everything runs on the phone ([DescribeScene]).
 */
@Composable
fun AssistPage(onSaved: (Photo) -> Unit, onCameraBusy: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    // An old InUse is forgotten here: this page's start decides afresh (Figma screen 36).
    val camera = remember { CameraController.get(context).apply { retry() } }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { camera.start() }
    LaunchedEffect(camera) { camera.state.collect { if (it == CameraState.InUse) onCameraBusy() } }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { camera.close() }

    val describe = remember { DescribeScene(context, camera) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { describe.start() }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { describe.stop() }
    val speech = remember { Speech(context) }
    DisposableEffect(Unit) { onDispose { speech.close() } }

    // Spoken guidance and vibration cues are switched in Settings; the header only reports them.
    val voice by rememberFlag(AssistSettings.SPOKEN_GUIDANCE, true)
    val haptics by rememberFlag(AssistSettings.VIBRATION_CUES, true)
    var autoShoot by rememberFlag(AssistSettings.AUTO_SHOOT, true)
    val capture = rememberCapturePhoto(camera, CaptureMode.Assist)
    val scene by describe.scene.collectAsStateWithLifecycle()
    val guidance = scene?.let(::guide)
    var said by remember { mutableStateOf<Pair<String, String>?>(null) }
    var describing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Cues(guidance.takeIf { said == null }, speech.takeIf { voice }, haptics)
    AutoShoot(guidance?.ready == true && autoShoot, capture, onSaved)

    val (headline, detail) = said ?: cardText(guidance)
    AssistScreen(
        state =
        AssistState(
            headline = headline,
            detail = detail,
            cue = guidance?.direction?.toCue()?.takeIf { said == null },
            face = scene?.faces?.firstOrNull()?.let { faceFrame(it, aspect(camera)) },
            voiceAndHaptics = voice || haptics,
            autoShoot = autoShoot,
            busy = describing
        ),
        onDescribe = {
            if (!describing) {
                describing = true
                scope.launch {
                    describe.describeView()?.let { d ->
                        said = d.sure to (d.notSure ?: "")
                        if (voice) speech.say(listOfNotNull(d.sure, d.notSure).joinToString(" "))
                    }
                    describing = false
                    delay(DESCRIPTION_MS)
                    said = null
                }
            }
        },
        onAutoShoot = { autoShoot = !autoShoot },
        onShutter = { if (capture.capture()) view.performHapticFeedback(HapticFeedbackConstants.CONFIRM) },
        preview = { LivePreview(camera) }
    )
}

/** Shoots once [ready] has held for [STEADY_MS]; a saved photo goes to [onSaved]. */
@Composable
private fun AutoShoot(ready: Boolean, capture: CapturePhoto, onSaved: (Photo) -> Unit) {
    val view = LocalView.current
    val status by capture.status.collectAsStateWithLifecycle()
    LaunchedEffect(ready) {
        if (ready) {
            delay(STEADY_MS)
            if (capture.capture()) view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        }
    }
    LaunchedEffect(status) { (status as? CaptureStatus.Saved)?.let { onSaved(it.photo) } }
}

/** A new headline is said ([speech], not too often) and ticked; "Hold still" gets a firmer confirm. */
@Composable
private fun Cues(guidance: Guidance?, speech: Speech?, haptics: Boolean) {
    val view = LocalView.current
    var lastSpoken by remember { mutableLongStateOf(0L) }
    LaunchedEffect(guidance?.headline) {
        val g = guidance ?: return@LaunchedEffect
        val now = SystemClock.elapsedRealtime()
        if (speech != null && now - lastSpoken > SPEAK_GAP_MS) {
            speech.say(g.headline)
            lastSpoken = now
        }
        if (haptics) view.performHapticFeedback(if (g.ready) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CLOCK_TICK)
    }
}

private fun cardText(guidance: Guidance?) = if (guidance == null) {
    "Starting the camera" to "Point the phone at what you want to photograph."
} else {
    guidance.headline to guidance.detail
}

private fun faceFrame(f: SeenFace, aspect: Float) =
    FaceFrame(f.x - f.width / 2, f.y - f.height / 2, f.x + f.width / 2, f.y + f.height / 2, aspect)

/** The upright preview's width / height. */
private fun aspect(camera: CameraController): Float {
    val p = camera.previewSize
    return if (camera.sensorOrientation % HALF_TURN != 0) p.height.toFloat() / p.width else p.width.toFloat() / p.height
}

private fun Direction.toCue() = when (this) {
    Direction.Left -> Cue.Left
    Direction.Right -> Cue.Right
    Direction.Up -> Cue.Up
    Direction.Down -> Cue.Down
}

/** The camera's live view; a new surface when the camera changes. */
@Composable
private fun LivePreview(camera: CameraController) {
    var surface by remember { mutableStateOf<Surface?>(null) }
    val selected by camera.selected.collectAsStateWithLifecycle()
    key(selected) {
        val preview = camera.previewSize
        ViewfinderSurface(
            overlays = OverlayFlags(grid = false, level = false, zebra = false, peaking = false),
            roll = 0f,
            contentAspect = aspect(camera),
            onSurfaceTexture = { texture ->
                texture.setDefaultBufferSize(preview.width, preview.height)
                surface?.release()
                surface = Surface(texture).also(camera::attachPreview)
            },
            onFirstFrame = {},
            modifier = Modifier.fillMaxSize()
        )
    }
}
