// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.camera

import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraDevice.StateCallback
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Screen 36 is for a camera another app holds, which comes back by itself; too many cameras, a
 * disabled camera and a broken one are failures with their own words.
 */
class CameraBusyTest {
    @Test
    fun only_in_use_errors_are_busy() {
        assertEquals(CameraState.InUse, stateAfterError(StateCallback.ERROR_CAMERA_IN_USE))
        assertEquals(CameraState.Failed(MAX_CAMERAS_REASON), stateAfterError(StateCallback.ERROR_MAX_CAMERAS_IN_USE))
        assertEquals(CameraState.Failed(DISABLED_REASON), stateAfterError(StateCallback.ERROR_CAMERA_DISABLED))
        assertTrue(stateAfterError(StateCallback.ERROR_CAMERA_DEVICE) is CameraState.Failed)
        assertTrue(stateAfterError(StateCallback.ERROR_CAMERA_SERVICE) is CameraState.Failed)
    }

    @Test
    fun access_exception_reasons_are_sorted_the_same_way() {
        assertEquals(CameraState.InUse, stateAfterAccessException(CameraAccessException.CAMERA_IN_USE))
        assertEquals(CameraState.Failed(MAX_CAMERAS_REASON), stateAfterAccessException(CameraAccessException.MAX_CAMERAS_IN_USE))
        assertEquals(CameraState.Failed(DISABLED_REASON), stateAfterAccessException(CameraAccessException.CAMERA_DISABLED))
        assertTrue(stateAfterAccessException(CameraAccessException.CAMERA_ERROR) is CameraState.Failed)
        assertTrue(stateAfterAccessException(CameraAccessException.CAMERA_DISCONNECTED) is CameraState.Failed)
    }

    @Test
    fun disconnect_is_busy_only_while_the_camera_is_unavailable() {
        assertEquals(CameraState.InUse, stateAfterDisconnect(cameraUnavailable = true))
        assertTrue(stateAfterDisconnect(cameraUnavailable = false) is CameraState.Failed)
    }

    @Test
    fun close_keeps_in_use_and_closes_everything_else() {
        assertEquals(CameraState.InUse, stateAfter(CameraState.InUse, CameraEvent.Close))
        assertEquals(CameraState.Closed, stateAfter(CameraState.Opening, CameraEvent.Close))
        assertEquals(CameraState.Closed, stateAfter(CameraState.Failed("x"), CameraEvent.Close))
    }

    @Test
    fun retry_and_availability_leave_in_use_only() {
        assertEquals(CameraState.Closed, stateAfter(CameraState.InUse, CameraEvent.Retry))
        assertEquals(CameraState.Closed, stateAfter(CameraState.InUse, CameraEvent.Available))
        assertEquals(CameraState.Opening, stateAfter(CameraState.Opening, CameraEvent.Available))
        assertEquals(CameraState.Failed("x"), stateAfter(CameraState.Failed("x"), CameraEvent.Retry))
    }
}
