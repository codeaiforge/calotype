// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.grantpermissions.api

import android.Manifest
import android.content.pm.PackageManager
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
 * onboarding page (Figma screens 6 and 11, M7).
 */
@Composable
fun rememberCameraAccess(): CameraAccess {
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    return CameraAccess(granted) { launcher.launch(Manifest.permission.CAMERA) }
}
