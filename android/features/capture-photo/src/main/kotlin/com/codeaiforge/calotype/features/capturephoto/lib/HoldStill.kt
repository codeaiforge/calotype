// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.capturephoto.lib

import android.util.Log
import com.codeaiforge.calotype.shared.camera.TakenFrames
import kotlin.coroutines.cancellation.CancellationException

/**
 * Frames taken after the press (#97): [take] runs the manual sequence. With frames, [taken] gets
 * them (and later resumes RAW as every capture does). Without (it failed, was aborted, timed out,
 * or the camera changed), RAW is resumed at once and [failed] tells the user.
 */
internal suspend fun holdStill(take: suspend () -> TakenFrames, resumeRaw: () -> Unit, failed: () -> Unit, taken: (TakenFrames) -> Unit) {
    val frames =
        try {
            take()
        } catch (e: CancellationException) {
            resumeRaw()
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception
        ) {
            Log.w("CalotypeCapture", "manual sequence failed", e)
            null
        }
    if (frames == null || frames.count == 0) {
        frames?.close()
        resumeRaw()
        failed()
    } else {
        taken(frames)
    }
}
