// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.camera

import android.util.Size

/** Capture-session states (docs/architecture/overview.md §5.5); capture and throttling follow in M6. */
sealed interface CameraState {
    data object Closed : CameraState

    data object Opening : CameraState

    /** Live. [rawSize] is null when the device could not stream RAW alongside the preview. */
    data class Previewing(val previewSize: Size, val rawSize: Size?) : CameraState

    /**
     * Another app holds the camera, too many cameras are open, or policy disabled it (screen locked,
     * app in the background). [CameraController] leaves this for [Closed] once the camera is free
     * again, so the page can reopen it (Figma screen 36).
     */
    data object InUse : CameraState

    data class Failed(val reason: String) : CameraState
}
