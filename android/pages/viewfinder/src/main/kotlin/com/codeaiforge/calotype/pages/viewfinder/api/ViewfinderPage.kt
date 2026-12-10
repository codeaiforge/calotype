// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.viewfinder.api

import android.view.HapticFeedbackConstants
import android.view.Surface
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.codeaiforge.calotype.entities.overlaysettings.api.loadOverlaySettings
import com.codeaiforge.calotype.entities.overlaysettings.api.saveOverlaySettings
import com.codeaiforge.calotype.entities.photo.api.Photo
import com.codeaiforge.calotype.entities.photo.api.PhotoLibrary
import com.codeaiforge.calotype.features.capturephoto.api.CaptureStatus
import com.codeaiforge.calotype.features.capturephoto.api.rememberCapturePhoto
import com.codeaiforge.calotype.features.grantpermissions.api.CameraAccess
import com.codeaiforge.calotype.features.grantpermissions.api.rememberCameraAccess
import com.codeaiforge.calotype.pages.viewfinder.ui.ViewfinderScreen
import com.codeaiforge.calotype.shared.camera.CameraController
import com.codeaiforge.calotype.shared.camera.CameraState
import com.codeaiforge.calotype.shared.gl.OverlayFlags
import com.codeaiforge.calotype.shared.gl.ViewfinderSurface
import com.codeaiforge.calotype.shared.gl.decodeImage
import com.codeaiforge.calotype.shared.lib.rememberDeviceRoll
import com.codeaiforge.calotype.widgets.shutterbar.api.ShutterBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Screen 1: the live viewfinder. The camera opens when the GL surface delivers a texture and
 * closes when the screen pauses. Reports "fully drawn" when the first camera frame is on screen,
 * which is the cold-start budget's end point (docs/performance-budgets.md).
 */
@Composable
fun ViewfinderPage(onOpenPhotos: () -> Unit = {}, onOpenSettings: () -> Unit = {}) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val access = rememberCameraAccess()
    // Shared with MainActivity, which may already have started it (cold-start budget).
    val camera = remember { CameraController.get(context) }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { if (access.granted) camera.start() }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { camera.close() }

    val state by camera.state.collectAsStateWithLifecycle()
    var settings by remember { mutableStateOf(loadOverlaySettings(context)) }
    val roll by rememberDeviceRoll(enabled = settings.level)
    var surface by remember { mutableStateOf<Surface?>(null) }

    val preview = camera.previewSize
    // The texture transform turns the landscape sensor image upright for a portrait screen.
    val contentAspect =
        if (camera.sensorOrientation % 180 != 0) preview.height.toFloat() / preview.width else preview.width.toFloat() / preview.height

    val capture = rememberCapturePhoto(camera)
    val captureStatus by capture.status.collectAsStateWithLifecycle()
    val framesReady by camera.frames.count.collectAsStateWithLifecycle()
    val view = LocalView.current
    val latest = rememberLatestPhoto(captureStatus)

    val (message, action) = cameraMessage(access, state)
    ViewfinderScreen(
        settings = settings,
        onSettingsChange = {
            settings = it
            saveOverlaySettings(context, it)
        },
        onOpenSettings = onOpenSettings,
        message = message,
        action = action,
        bottom = {
            ShutterBar(
                enabled = state is CameraState.Previewing && framesReady >= MIN_FRAMES,
                status = statusText(captureStatus),
                onShutter = { if (capture.capture()) view.performHapticFeedback(HapticFeedbackConstants.CONFIRM) },
                thumbnail = latest?.second,
                onOpenPhotos = onOpenPhotos.takeIf { latest != null }
            )
        }
    ) {
        if (access.granted) {
            ViewfinderSurface(
                overlays = OverlayFlags(settings.grid, settings.level, settings.zebra, settings.peaking),
                roll = roll,
                contentAspect = contentAspect,
                onSurfaceTexture = { texture ->
                    texture.setDefaultBufferSize(preview.width, preview.height)
                    surface?.release()
                    surface = Surface(texture).also(camera::attachPreview)
                },
                onFirstFrame = { activity?.reportFullyDrawn() },
                modifier = Modifier.fillMaxSize()
            )
        }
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
private const val MS_PER_S = 1000.0

/** The 52 dp thumbnail at up to xxxhdpi, in px. */
private const val THUMBNAIL_SIDE = 208

private fun statusText(status: CaptureStatus): String? = when (status) {
    CaptureStatus.Idle -> null
    is CaptureStatus.Working -> "${status.step}…"
    is CaptureStatus.Saved -> "Saved · ${status.framesMerged} frames merged · %.1f s".format(status.developMs / MS_PER_S)
    is CaptureStatus.Failed -> status.reason
}
