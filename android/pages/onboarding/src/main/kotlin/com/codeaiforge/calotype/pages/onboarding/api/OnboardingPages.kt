// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.onboarding.api

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.codeaiforge.calotype.features.grantpermissions.api.hasCameraAccess
import com.codeaiforge.calotype.features.grantpermissions.api.openAppSettings
import com.codeaiforge.calotype.features.grantpermissions.api.rememberCameraAccess
import com.codeaiforge.calotype.pages.onboarding.ui.CameraOffScreen
import com.codeaiforge.calotype.pages.onboarding.ui.FirstLaunchScreen
import com.codeaiforge.calotype.shared.config.readFlag
import com.codeaiforge.calotype.shared.config.writeFlag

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
    FirstLaunchScreen(onAllowCamera = access.request, onPrivacy = onPrivacy)
}

/** Screen 11: camera refused. Comes back to life when access is allowed in the settings. */
@Composable
fun CameraOffPage(onGranted: () -> Unit, onViewPhotos: () -> Unit) {
    val context = LocalContext.current
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { if (hasCameraAccess(context)) onGranted() }
    CameraOffScreen(onOpenSettings = { openAppSettings(context) }, onViewPhotos = onViewPhotos)
}
