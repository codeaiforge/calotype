// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.viewfinder.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.codeaiforge.calotype.shared.camera.CameraController
import com.codeaiforge.calotype.shared.camera.CameraState

/** The camera's state; it closes when the screen pauses, and another app holding it sends the page away (Figma screen 36). */
@Composable
internal fun rememberCameraState(camera: CameraController, onCameraBusy: () -> Unit): CameraState {
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { camera.close() }
    val state by camera.state.collectAsStateWithLifecycle()
    LaunchedEffect(state) { if (state == CameraState.InUse) onCameraBusy() }
    return state
}
