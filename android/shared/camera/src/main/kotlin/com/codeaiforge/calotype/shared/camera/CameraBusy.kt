// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.camera

import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraDevice.StateCallback

/*
 * Screen 36 ("The camera is busy") promises that Calotype reconnects by itself, which only holds
 * when another app holds *this* camera: the camera manager then reports it available again when
 * that app lets go. Too many cameras open and a camera disabled by policy never come back that way,
 * so they are failures with their own words; the next start (screen shown again) tries again.
 */

/** Why a camera that would not open is not simply busy: too many open in other apps. */
internal const val MAX_CAMERAS_REASON = "Other apps have too many cameras open. Close them and come back to Calotype."

/** The phone's policy (a work profile, a device admin) has turned the camera off. */
internal const val DISABLED_REASON = "The camera is turned off on this phone by a policy. Calotype cannot use it."

/** The state after a CameraDevice error. */
internal fun stateAfterError(error: Int): CameraState = when (error) {
    StateCallback.ERROR_CAMERA_IN_USE -> CameraState.InUse
    StateCallback.ERROR_MAX_CAMERAS_IN_USE -> CameraState.Failed(MAX_CAMERAS_REASON)
    StateCallback.ERROR_CAMERA_DISABLED -> CameraState.Failed(DISABLED_REASON)
    else -> CameraState.Failed("The camera stopped (error $error).")
}

/** The state after openCamera threw. */
internal fun stateAfterAccessException(reason: Int): CameraState = when (reason) {
    CameraAccessException.CAMERA_IN_USE -> CameraState.InUse
    CameraAccessException.MAX_CAMERAS_IN_USE -> CameraState.Failed(MAX_CAMERAS_REASON)
    CameraAccessException.CAMERA_DISABLED -> CameraState.Failed(DISABLED_REASON)
    else -> CameraState.Failed("The camera is not available: $reason.")
}

/**
 * The state after the camera disconnected: busy only while the camera manager reports it
 * unavailable (another app took it); otherwise the camera went away for some other reason.
 */
internal fun stateAfterDisconnect(cameraUnavailable: Boolean): CameraState =
    if (cameraUnavailable) CameraState.InUse else CameraState.Failed("The camera disconnected.")

/** What happens to the state outside the open callbacks. */
internal enum class CameraEvent {
    /** The page closed the camera: closing does not free a camera another app holds. */
    Close,

    /** Try again on screen 36, or a new start. */
    Retry,

    /** The camera manager reports the camera free again. */
    Available
}

/** The state after [event]: only Retry and Available leave [CameraState.InUse]. */
internal fun stateAfter(state: CameraState, event: CameraEvent): CameraState = when (event) {
    CameraEvent.Close -> if (state == CameraState.InUse) state else CameraState.Closed
    CameraEvent.Retry, CameraEvent.Available -> if (state == CameraState.InUse) CameraState.Closed else state
}
