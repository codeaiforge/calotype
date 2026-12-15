// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.viewfinder.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.codeaiforge.calotype.features.capturephoto.api.CaptureStatus
import com.codeaiforge.calotype.features.capturephoto.api.SelfTimerCapture
import com.codeaiforge.calotype.features.manualexposure.api.FOCUS_HINT
import com.codeaiforge.calotype.shared.camera.CameraController
import com.codeaiforge.calotype.shared.camera.Facing

/** Under the shutter while the front camera is on (Figma screen 24, node 21:187). */
private const val FRONT_CAPTION = "Your photo is saved as others see you (not mirrored)"

/** Under the shutter while the next shot waits for memory (ADR-0031). */
internal const val WAIT_CAPTION = "The phone is low on memory. Next shot in a moment."

private const val MS_PER_S = 1000.0

/** The text under the shutter for the screen's state, else [zoomHint] while pinching. */
@Composable
internal fun shutterText(
    timer: SelfTimerCapture,
    status: CaptureStatus,
    camera: CameraController,
    facing: Facing,
    waits: Boolean,
    mode: ViewfinderMode,
    zoomHint: String?
): String? {
    val counting by timer.running.collectAsStateWithLifecycle()
    val focusSet = camera.metering.collectAsStateWithLifecycle().value.point != null
    return shutterStatus(counting, status, facing, focusSet, waits, mode.isPortrait) ?: zoomHint
}

/**
 * Under the shutter: the self-timer's cancel hint, the memory wait, the capture's state, the
 * Portrait footer (#78), the front-camera note, else the focus hint (Figma 30).
 */
internal fun shutterStatus(
    counting: Boolean,
    status: CaptureStatus,
    facing: Facing,
    focusSet: Boolean,
    waits: Boolean,
    portrait: Boolean = false
): String? {
    // In Portrait the footer stays after an ordinary save; only "no person" replaces it.
    val shown = statusText(status).takeUnless { portrait && status is CaptureStatus.Saved && !status.noPerson }
    return CANCEL_CAPTION.takeIf { counting } ?: WAIT_CAPTION.takeIf { waits } ?: shown
        ?: PORTRAIT_FOOTER.takeIf { portrait } ?: FRONT_CAPTION.takeIf { facing == Facing.Front } ?: FOCUS_HINT.takeIf { focusSet }
}

internal fun statusText(status: CaptureStatus): String? = when (status) {
    CaptureStatus.Idle -> null
    // Figma screen 7: the photo finishes on its own; the shutter is ready.
    is CaptureStatus.Working -> "Keep shooting. Photos finish in the background."
    is CaptureStatus.Saved if status.noPerson -> NO_PERSON_TEXT
    is CaptureStatus.Saved -> "Saved · ${status.framesMerged} frames merged · %.1f s".format(status.developMs / MS_PER_S)
    is CaptureStatus.Failed -> status.reason
    is CaptureStatus.HoldingStill -> status.caption
}
