// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.viewfinder.api

import android.view.Surface
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.codeaiforge.calotype.entities.camerasession.api.PhotoAspect
import com.codeaiforge.calotype.entities.camerasession.api.SelfTimer
import com.codeaiforge.calotype.entities.overlaysettings.api.OverlaySettings
import com.codeaiforge.calotype.entities.overlaysettings.api.loadOverlaySettings
import com.codeaiforge.calotype.entities.overlaysettings.api.saveOverlaySettings
import com.codeaiforge.calotype.entities.photo.api.Photo
import com.codeaiforge.calotype.entities.photo.api.PhotoLibrary
import com.codeaiforge.calotype.features.capturephoto.api.CaptureStatus
import com.codeaiforge.calotype.features.capturephoto.api.DevelopProgress
import com.codeaiforge.calotype.features.capturephoto.api.rememberAfterShutter
import com.codeaiforge.calotype.features.capturephoto.api.rememberCapturePhoto
import com.codeaiforge.calotype.features.capturephoto.api.rememberSelfTimer
import com.codeaiforge.calotype.features.capturephoto.api.rememberSteadiness
import com.codeaiforge.calotype.features.grantpermissions.api.CameraAccess
import com.codeaiforge.calotype.features.grantpermissions.api.rememberCameraAccess
import com.codeaiforge.calotype.features.manualexposure.api.FOCUS_HINT
import com.codeaiforge.calotype.features.manualexposure.api.FocusAndExposure
import com.codeaiforge.calotype.features.switchlens.api.CameraFlip
import com.codeaiforge.calotype.features.switchlens.api.Zoomer
import com.codeaiforge.calotype.features.switchlens.api.pinchToZoom
import com.codeaiforge.calotype.pages.viewfinder.ui.AspectMask
import com.codeaiforge.calotype.pages.viewfinder.ui.CANCEL_CAPTION
import com.codeaiforge.calotype.pages.viewfinder.ui.PhotoOptions
import com.codeaiforge.calotype.pages.viewfinder.ui.SelfTimerOverlay
import com.codeaiforge.calotype.pages.viewfinder.ui.SystemAlerts
import com.codeaiforge.calotype.pages.viewfinder.ui.ViewfinderScreen
import com.codeaiforge.calotype.pages.viewfinder.ui.ViewfinderZoom
import com.codeaiforge.calotype.pages.viewfinder.ui.ZOOM_HINT
import com.codeaiforge.calotype.pages.viewfinder.ui.ZoomControls
import com.codeaiforge.calotype.pages.viewfinder.ui.rememberPhotoChoices
import com.codeaiforge.calotype.pages.viewfinder.ui.rememberShoot
import com.codeaiforge.calotype.pages.viewfinder.ui.rememberViewfinderZoom
import com.codeaiforge.calotype.shared.camera.CameraController
import com.codeaiforge.calotype.shared.camera.CameraState
import com.codeaiforge.calotype.shared.camera.Facing
import com.codeaiforge.calotype.shared.gl.OverlayFlags
import com.codeaiforge.calotype.shared.gl.ViewfinderSurface
import com.codeaiforge.calotype.shared.gl.decodeImage
import com.codeaiforge.calotype.shared.lib.rememberDeviceRoll
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import com.codeaiforge.calotype.shared.ui.theme.CalotypeRadius
import com.codeaiforge.calotype.shared.ui.theme.CalotypeType
import com.codeaiforge.calotype.widgets.lensswitcher.api.LensOption
import com.codeaiforge.calotype.widgets.modestrip.api.ModeStrip
import com.codeaiforge.calotype.widgets.processingcard.api.NextShotPill
import com.codeaiforge.calotype.widgets.processingcard.api.ProcessingCard
import com.codeaiforge.calotype.widgets.processingcard.api.WAITING_TEXT
import com.codeaiforge.calotype.widgets.shutterbar.api.ShutterBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Screen 1: the live viewfinder. The camera opens when the GL surface delivers a texture and
 * closes when the screen pauses. Reports "fully drawn" when the first camera frame is on screen,
 * which is the cold-start budget's end point (docs/performance-budgets.md).
 */
@Composable
fun ViewfinderPage(onOpenPhotos: () -> Unit, onOpenSettings: () -> Unit, onOpenAssist: () -> Unit, onCameraBusy: () -> Unit) {
    val context = LocalContext.current
    val access = rememberCameraAccess()
    // Shared with MainActivity, which may have started it (cold-start budget). An old InUse is stale: start decides afresh.
    val camera = remember { CameraController.get(context).apply { retry() } }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { if (access.granted) camera.start() }
    val capture = rememberCapturePhoto(camera)
    // Self-timer (Figma screen 32): pausing the screen cancels the countdown.
    val timer = rememberSelfTimer(capture, camera)
    // Photo options (Figma screen 33): aspect and self-timer, opened by the top bar's settings button.
    val choices = rememberPhotoChoices()
    val countdown by timer.remaining.collectAsStateWithLifecycle()
    val counting by timer.running.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { camera.close() }
    val state by camera.state.collectAsStateWithLifecycle()
    LaunchedEffect(state) { if (state == CameraState.InUse) onCameraBusy() } // Figma screen 36
    val facing by camera.facing.collectAsStateWithLifecycle()
    val selected by camera.selected.collectAsStateWithLifecycle()
    var settings by remember { mutableStateOf(loadOverlaySettings(context)) }

    val captureStatus by capture.status.collectAsStateWithLifecycle()
    val framesReady by camera.frames.count.collectAsStateWithLifecycle()
    val latest = rememberLatestPhoto(captureStatus)
    val (progress, waits) = rememberAfterShutter(capture)

    val (message, action) = cameraMessage(access, state)
    val shoot = rememberShoot(timer, choices, state is CameraState.Previewing, shutterReady(state, framesReady, waits))
    val zoomer = remember(camera) { Zoomer(camera) }
    val zoom = rememberViewfinderZoom(camera, zoomer)
    val focusSet = camera.metering.collectAsStateWithLifecycle().value.point != null
    ViewfinderScreen(
        settings = settings,
        onSettingsChange = {
            settings = it
            saveOverlaySettings(context, it)
        },
        onOpenSettings = { choices.open = true },
        message = message,
        action = action,
        top = { NextShotPill(developing = progress != null, waits) },
        bottom = {
            ModeStrip(listOf(PHOTO, ASSIST), active = PHOTO, onSelect = { if (it == ASSIST) onOpenAssist() })
            ShutterBar(
                enabled = shutterReady(state, framesReady, waits),
                status = shutterStatus(counting, captureStatus, facing, focusSet, waits) ?: ZOOM_HINT.takeIf { zoom.zooming },
                onShutter = shoot,
                steadiness = rememberSteadiness(camera).value,
                thumbnail = progress?.quick ?: latest?.second,
                onOpenPhotos = onOpenPhotos.takeIf { latest != null || progress != null },
                processing = progress?.fraction,
                pending = progress?.pending ?: 0,
                disabledReason = shutterWait(waits),
                // Hidden, not disabled, when one side has no RAW camera (Figma: Camera flip).
                trailing = if (camera.canSwitch) ({ CameraFlip(facing, onSwitch = camera::switchFacing) }) else null
            )
        }
    ) {
        if (access.granted) {
            CameraArea(camera, settings, choices.aspect, facing, zoom, zoomer, progress) {
                if (choices.timer != SelfTimer.Off) SelfTimerOverlay(choices.timer.label, countdown)
            }
        }
    }
    PhotoOptions(choices, selected, onOpenSettings)
    SystemAlerts((captureStatus as? CaptureStatus.Saved)?.photo)
}

/**
 * The live camera with what sits over it: [overlay], then, while a photo develops, the processing
 * card (Figma screen 7), else the front-camera chip or the zoom controls.
 */
@Composable
private fun BoxScope.CameraArea(
    camera: CameraController,
    settings: OverlaySettings,
    aspect: PhotoAspect,
    facing: Facing,
    zoom: ViewfinderZoom,
    zoomer: Zoomer,
    progress: DevelopProgress?,
    overlay: @Composable BoxScope.() -> Unit
) {
    val activity = LocalActivity.current
    val onFirstFrame: () -> Unit = { activity?.reportFullyDrawn() }
    val selected by camera.selected.collectAsStateWithLifecycle()
    val state by camera.state.collectAsStateWithLifecycle()
    val focus = state is CameraState.Previewing
    // Pinch outside the per-camera surface, so one pinch carries on across a lens change.
    Box(Modifier.matchParentSize().pinchToZoom(zoomer)) {
        LiveCamera(camera, selected, settings, aspect, onFirstFrame, zoom = zoom.crop)
        // Tap to focus (#70) inside the pinch box: one finger reaches it, two fingers zoom.
        if (focus) FocusAndExposure(camera)
    }
    overlay()
    when {
        // Figma screen 7: 12 dp from the preview's sides and bottom, where the zoom controls were.
        progress != null -> ProcessingCard(progress, Modifier.align(Alignment.BottomCenter).padding(12.dp))
        facing == Facing.Front -> FrontCameraChip(Modifier.align(Alignment.BottomCenter).padding(bottom = 22.dp))
        // Figma screens 1 and 31: lens switcher or zoom ruler, 12 dp from the preview's bottom.
        else -> ZoomControls(zoom, camera.backChoices.map { LensOption(it.id, it.zoom, it.equivalentMm) }, selected, zoomer::zoomTo)
    }
}

/** The GL preview with its overlays. A new surface per camera (lens or side): each has its own preview size. */
@Composable
private fun LiveCamera(
    camera: CameraController,
    cameraId: String?,
    settings: OverlaySettings,
    aspect: PhotoAspect,
    onFirstFrame: () -> Unit,
    zoom: Float
) {
    val roll by rememberDeviceRoll(enabled = settings.level)
    var surface by remember { mutableStateOf<Surface?>(null) }
    key(cameraId) {
        val preview = camera.previewSize
        // The texture transform turns the landscape sensor image upright for a portrait screen.
        val contentAspect =
            if (camera.sensorOrientation % 180 != 0) preview.height.toFloat() / preview.width else preview.width.toFloat() / preview.height
        ViewfinderSurface(
            overlays = OverlayFlags(settings.grid, settings.level, settings.zebra, settings.peaking),
            roll = roll,
            contentAspect = contentAspect,
            onSurfaceTexture = { texture ->
                texture.setDefaultBufferSize(preview.width, preview.height)
                surface?.release()
                surface = Surface(texture).also(camera::attachPreview)
            },
            onFirstFrame = onFirstFrame,
            modifier = Modifier.fillMaxSize(),
            zoom = zoom
        )
        // What the chosen shape crops away is dimmed (#73).
        AspectMask(contentAspect, aspect.portraitRatio, Modifier.fillMaxSize())
    }
}

/** Under the shutter while the front camera is on (Figma screen 24, node 21:187). */
private const val FRONT_CAPTION = "Your photo is saved as others see you (not mirrored)"

/** "Front camera · mirrored preview" over the preview (Figma node 21:252). */
@Composable
private fun FrontCameraChip(modifier: Modifier = Modifier) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier =
        modifier
            .background(CalotypeColor.Scrim75, RoundedCornerShape(CalotypeRadius.R16))
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text("Front camera", style = CalotypeType.Text13Medium, color = CalotypeColor.TextPrimary)
        Text("· mirrored preview", style = CalotypeType.Text13Regular, color = CalotypeColor.TextSecondary)
    }
}

/** What the preview area says instead of a picture, and its button, if anything. */
private fun cameraMessage(access: CameraAccess, state: CameraState): Pair<String?, Pair<String, () -> Unit>?> = when {
    !access.granted -> "Calotype needs the camera to show the viewfinder." to ("Allow camera" to access.request)
    state is CameraState.Failed -> state.reason to null
    else -> null to null
}

/** The newest photo and its thumbnail: loaded at start, and again after each save. */
@Composable
private fun rememberLatestPhoto(captureStatus: CaptureStatus): Pair<Photo, ImageBitmap?>? {
    val context = LocalContext.current
    val library = remember { PhotoLibrary(context.applicationContext) }
    var latest by remember { mutableStateOf<Pair<Photo, ImageBitmap?>?>(null) }
    LaunchedEffect(captureStatus is CaptureStatus.Saved) {
        latest =
            withContext(Dispatchers.IO) {
                // The newest photo still in the gallery (not deleted or in the trash).
                library.photos().firstNotNullOfOrNull { photo ->
                    library.jpeg(photo)?.let {
                        photo to
                            decodeImage(context, it, THUMBNAIL_SIDE)
                    }
                }
            }
    }
    return latest
}

/** Fewer frames than this merge too little to be worth a shot; the ring refills in ~0.15 s. */
private const val MIN_FRAMES = 4
private const val PHOTO = "Photo"
private const val ASSIST = "Assist"
private const val MS_PER_S = 1000.0

/** The 52 dp thumbnail at up to xxxhdpi, in px. */
private const val THUMBNAIL_SIDE = 208

/** The shutter works once the preview is live, enough frames are in the ring and no shot waits for memory. */
private fun shutterReady(state: CameraState, framesReady: Int, waits: Boolean) =
    state is CameraState.Previewing && framesReady >= MIN_FRAMES && !waits

/** What TalkBack says for a disabled shutter. */
private fun shutterWait(waits: Boolean) = if (waits) WAITING_TEXT else "Getting frames ready"

/** Under the shutter while the next shot waits for memory (ADR-0031). */
internal const val WAIT_CAPTION = "The phone is low on memory. Next shot in a moment."

/**
 * Under the shutter: the self-timer's cancel hint, the memory wait, the capture's state, the
 * front-camera note, else the focus hint (Figma 30).
 */
private fun shutterStatus(counting: Boolean, status: CaptureStatus, facing: Facing, focusSet: Boolean, waits: Boolean): String? =
    CANCEL_CAPTION.takeIf { counting } ?: WAIT_CAPTION.takeIf { waits } ?: statusText(status)
        ?: FRONT_CAPTION.takeIf { facing == Facing.Front } ?: FOCUS_HINT.takeIf { focusSet }

private fun statusText(status: CaptureStatus): String? = when (status) {
    CaptureStatus.Idle -> null
    // Figma screen 7: the photo finishes on its own; the shutter is ready.
    is CaptureStatus.Working -> "Keep shooting. Photos finish in the background."
    is CaptureStatus.Saved -> "Saved · ${status.framesMerged} frames merged · %.1f s".format(status.developMs / MS_PER_S)
    is CaptureStatus.Failed -> status.reason
    is CaptureStatus.HoldingStill -> status.caption
}
