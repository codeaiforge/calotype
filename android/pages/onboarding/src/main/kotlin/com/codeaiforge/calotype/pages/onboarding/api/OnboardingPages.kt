// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.onboarding.api

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.codeaiforge.calotype.features.grantpermissions.api.hasCameraAccess
import com.codeaiforge.calotype.features.grantpermissions.api.openAppSettings
import com.codeaiforge.calotype.features.grantpermissions.api.rememberCameraAccess
import com.codeaiforge.calotype.pages.onboarding.ui.CameraBusyScreen
import com.codeaiforge.calotype.pages.onboarding.ui.CameraOffScreen
import com.codeaiforge.calotype.pages.onboarding.ui.FirstLaunchScreen
import com.codeaiforge.calotype.pages.onboarding.ui.NoRawScreen
import com.codeaiforge.calotype.shared.camera.CameraController
import com.codeaiforge.calotype.shared.camera.CameraFacts
import com.codeaiforge.calotype.shared.camera.CameraState
import com.codeaiforge.calotype.shared.camera.cameraFacts
import com.codeaiforge.calotype.shared.config.readFlag
import com.codeaiforge.calotype.shared.config.writeFlag
import com.codeaiforge.calotype.shared.ui.theme.CalotypeColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

private const val SEEN_FLAG = "onboarding_seen"

/** Where the app starts: the viewfinder with camera access, else first launch, else screen 11. */
enum class StartScreen { Viewfinder, FirstLaunch, CameraOff }

fun startScreen(context: Context): StartScreen = when {
    hasCameraAccess(context) -> StartScreen.Viewfinder
    !readFlag(context, SEEN_FLAG, false) -> StartScreen.FirstLaunch
    else -> StartScreen.CameraOff
}

/** Screen 6: asks for the camera once, then goes on with the answer. */
@Composable
fun FirstLaunchPage(onGranted: () -> Unit, onDenied: () -> Unit, onPrivacy: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val access =
        rememberCameraAccess { granted ->
            writeFlag(context, SEEN_FLAG, true)
            if (granted) onGranted() else onDenied()
        }
    // Unknown (null) for the few ms the cameras take to read: neither promise shows until then.
    var rawMerging by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(Unit) { rawMerging = !lacksRaw(readCameras(context)) }
    FirstLaunchScreen(onAllowCamera = access.request, onPrivacy = onPrivacy, rawMerging = rawMerging)
}

/**
 * Screen 38, once, after the camera is allowed: no back camera gives apps RAW, so Calotype
 * cannot make photos here. Goes straight on when there is RAW or the notice was already seen.
 */
@Composable
fun NoRawPage(onContinue: () -> Unit) {
    val context = LocalContext.current.applicationContext
    NoRawPage(onContinue, cameras = { readCameras(context) })
}

/** [NoRawPage] with the camera list injected, for tests. */
@Composable
internal fun NoRawPage(onContinue: () -> Unit, cameras: suspend () -> List<CameraFacts>) {
    val context = LocalContext.current.applicationContext
    var show by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (readFlag(context, NO_RAW_SEEN, false) || !lacksRaw(cameras())) onContinue() else show = true }
    if (show) {
        NoRawScreen(onContinue = {
            writeFlag(context, NO_RAW_SEEN, true)
            onContinue()
        })
    } else {
        Box(Modifier.fillMaxSize().background(CalotypeColor.BgCanvas))
    }
}

private const val NO_RAW_SEEN = "no_raw_seen"

/** No back camera gives apps RAW. An empty list (the cameras could not be read) is not proof. */
internal fun lacksRaw(cameras: List<CameraFacts>): Boolean = cameras.isNotEmpty() && cameras.none { it.facing == "back" && it.raw }

/**
 * Every camera's facts, read straight from the camera manager (tens of ms), not from the hardware
 * snapshot (ADR-0029), whose first run includes the GPU self-test.
 */
private suspend fun readCameras(context: Context): List<CameraFacts> = withContext(Dispatchers.IO) { cameraFacts(context) }

/** Screen 11: camera refused. Comes back to life when access is allowed in the settings. */
@Composable
fun CameraOffPage(onGranted: () -> Unit, onViewPhotos: () -> Unit) {
    val context = LocalContext.current
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { if (hasCameraAccess(context)) onGranted() }
    CameraOffScreen(onOpenSettings = { openAppSettings(context) }, onViewPhotos = onViewPhotos)
}

/**
 * Screen 36: another app holds the camera. Once the camera leaves InUse (it became free, or Try
 * again) [onRetry] goes back to the viewfinder, which reopens it; still busy brings it back here.
 */
@Composable
fun CameraBusyPage(onRetry: () -> Unit, onViewPhotos: () -> Unit) {
    val context = LocalContext.current
    val camera = remember { CameraController.get(context) }
    CameraBusyPage(camera.state, onTryAgain = camera::retry, onRetry = onRetry, onViewPhotos = onViewPhotos)
}

/** [CameraBusyPage] on any camera [state], for tests: [onRetry] once it leaves InUse. */
@Composable
internal fun CameraBusyPage(state: StateFlow<CameraState>, onTryAgain: () -> Unit, onRetry: () -> Unit, onViewPhotos: () -> Unit) {
    val current by state.collectAsStateWithLifecycle()
    LaunchedEffect(current) { if (current != CameraState.InUse) onRetry() }
    CameraBusyScreen(onTryAgain = onTryAgain, onViewPhotos = onViewPhotos)
}
