// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.grantpermissions.api

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/** Whether Calotype may use the camera, and how to ask. */
class CameraAccess internal constructor(val granted: Boolean, val request: () -> Unit)

/**
 * Camera permission state. The explanation screens before asking and after a refusal are the
 * onboarding page (Figma screens 6 and 11).
 */
@Composable
fun rememberCameraAccess(onResult: (Boolean) -> Unit = {}): CameraAccess {
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(hasCameraAccess(context))
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        onResult(it)
    }
    return CameraAccess(granted) { launcher.launch(Manifest.permission.CAMERA) }
}

/** Opens Calotype's page in the phone's settings, where the camera permission can be turned on. */
fun openAppSettings(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
}

/** Whether the camera permission is granted right now (e.g. after a visit to the settings). */
fun hasCameraAccess(context: Context): Boolean =
    context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
