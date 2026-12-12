// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.camera

import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraDevice.StateCallback
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Screen 36 is for a camera someone else holds; a broken camera stays a failure. */
class CameraBusyTest {
    @Test
    fun in_use_and_disabled_errors_are_busy() {
        assertTrue(isBusyError(StateCallback.ERROR_CAMERA_IN_USE))
        assertTrue(isBusyError(StateCallback.ERROR_MAX_CAMERAS_IN_USE))
        assertTrue(isBusyError(StateCallback.ERROR_CAMERA_DISABLED))
        assertFalse(isBusyError(StateCallback.ERROR_CAMERA_DEVICE))
        assertFalse(isBusyError(StateCallback.ERROR_CAMERA_SERVICE))
    }

    @Test
    fun access_exception_reasons_are_sorted_the_same_way() {
        assertTrue(isBusyReason(CameraAccessException.CAMERA_IN_USE))
        assertTrue(isBusyReason(CameraAccessException.MAX_CAMERAS_IN_USE))
        assertTrue(isBusyReason(CameraAccessException.CAMERA_DISABLED))
        assertFalse(isBusyReason(CameraAccessException.CAMERA_ERROR))
        assertFalse(isBusyReason(CameraAccessException.CAMERA_DISCONNECTED))
    }
}
