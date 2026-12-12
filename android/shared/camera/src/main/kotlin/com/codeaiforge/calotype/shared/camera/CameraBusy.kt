// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.camera

import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraDevice.StateCallback

/** CameraDevice errors that mean "someone else has the camera", not a broken camera (Figma screen 36). */
internal fun isBusyError(error: Int): Boolean =
    error in setOf(StateCallback.ERROR_CAMERA_IN_USE, StateCallback.ERROR_MAX_CAMERAS_IN_USE, StateCallback.ERROR_CAMERA_DISABLED)

/** The same for a [CameraAccessException.reason]. */
internal fun isBusyReason(reason: Int): Boolean =
    reason in setOf(CameraAccessException.CAMERA_IN_USE, CameraAccessException.MAX_CAMERAS_IN_USE, CameraAccessException.CAMERA_DISABLED)
