// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.viewfinder.api

import android.view.Surface
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.codeaiforge.calotype.entities.overlaysettings.api.OverlaySettings
import com.codeaiforge.calotype.features.grantpermissions.api.rememberCameraAccess
import com.codeaiforge.calotype.pages.viewfinder.ui.ViewfinderScreen
import com.codeaiforge.calotype.shared.camera.CameraController
import com.codeaiforge.calotype.shared.camera.CameraState
import com.codeaiforge.calotype.shared.gl.OverlayFlags
import com.codeaiforge.calotype.shared.gl.ViewfinderSurface
import com.codeaiforge.calotype.shared.lib.rememberDeviceRoll

/**
 * Screen 1: the live viewfinder. The camera opens when the GL surface delivers a texture and
 * closes when the screen pauses. Reports "fully drawn" when the first camera frame is on screen,
 * which is the cold-start budget's end point (docs/performance-budgets.md).
 */
@Composable
fun ViewfinderPage() {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val access = rememberCameraAccess()
    // Shared with MainActivity, which may already have started it (cold-start budget).
    val camera = remember { CameraController.get(context) }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { if (access.granted) camera.start() }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { camera.close() }

    val state by camera.state.collectAsStateWithLifecycle()
    // ponytail: overlay choices live in memory; persisted with the settings page (M7).
    var settings by remember { mutableStateOf(OverlaySettings()) }
    val roll by rememberDeviceRoll(enabled = settings.level)
    var surface by remember { mutableStateOf<Surface?>(null) }

    val preview = camera.previewSize
    // The texture transform turns the landscape sensor image upright for a portrait screen.
    val contentAspect =
        if (camera.sensorOrientation % 180 != 0) preview.height.toFloat() / preview.width else preview.width.toFloat() / preview.height

    val (message, action) =
        when {
            !access.granted -> "Calotype needs the camera to show the viewfinder." to ("Allow camera" to access.request)
            state is CameraState.Failed -> (state as CameraState.Failed).reason to null
            else -> null to null
        }

    ViewfinderScreen(
        settings = settings,
        onSettingsChange = { settings = it },
        message = message,
        action = action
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
