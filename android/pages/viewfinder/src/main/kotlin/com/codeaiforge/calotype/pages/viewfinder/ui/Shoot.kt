// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.pages.viewfinder.ui

import android.view.HapticFeedbackConstants.CONFIRM
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalView
import com.codeaiforge.calotype.features.capturephoto.api.NightCapture
import com.codeaiforge.calotype.features.capturephoto.api.SelfTimerCapture
import com.codeaiforge.calotype.features.capturephoto.api.VolumeShutter

/**
 * The shutter's action for the on-screen shutter and the volume keys alike (#102): the self-timer's,
 * with a haptic tick when a photo is taken. The volume keys are the shutter only while [previewing],
 * and act only when the shutter is [ready]. In Night (#76) both start [night]'s shot instead;
 * in Portrait (#78) the photo carries the slider's f-number [portrait].
 */
@Composable
internal fun rememberShoot(
    timer: SelfTimerCapture,
    choices: PhotoChoices,
    previewing: Boolean,
    ready: Boolean,
    night: NightCapture? = null,
    portrait: Float? = null
): () -> Unit {
    val view = LocalView.current
    val shoot =
        night?.let { { if (it.shoot()) view.performHapticFeedback(CONFIRM) } }
            ?: { timer.shutter(choices.timer.seconds, portrait) { if (it) view.performHapticFeedback(CONFIRM) } }
    VolumeShutter(previewing, ready, shoot)
    return shoot
}
