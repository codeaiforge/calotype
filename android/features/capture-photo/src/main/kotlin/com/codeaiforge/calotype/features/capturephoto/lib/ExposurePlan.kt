// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.capturephoto.lib

import android.util.Log
import com.codeaiforge.calotype.shared.camera.CameraController
import com.codeaiforge.calotype.shared.camera.ExposureNow
import java.util.Locale
import uniffi.calotype_ffi.BurstExposurePlan
import uniffi.calotype_ffi.ExposureScene
import uniffi.calotype_ffi.planBurstExposure

private const val NS_PER_MS = 1e6

private const val LINE =
    "burst source=%s motion=%s ois=%s ae=%.1fms/ISO%d chosen=%.1fms/ISO%d frames=%d blur_px=%.1f noise=%.2f rule=%s"

/**
 * The frames' exposure for this shot (#97, ADR-0035): the camera's own, or longer frames after
 * the press when it is dim and the hand steady, as [applied] allows. Null before the camera
 * reported a frame.
 */
internal fun planExposure(camera: CameraController, afterPressOn: Boolean): BurstExposurePlan? {
    val now = camera.exposureNow() ?: return null
    val plan =
        runCatching { planBurstExposure(sceneOf(now, camera.motionDegPerS())) }
            .onFailure { Log.w("CalotypeCapture", "exposure rule failed", it) }
            .getOrNull() ?: return null
    return applied(plan, afterPressOn, now.manual)
}

/** The rule's input from the camera's state and the hand's motion (deg/s, null without a gyroscope). */
internal fun sceneOf(now: ExposureNow, motionDegPerS: Float?) = ExposureScene(
    aeExposureNs = now.exposureNs.toULong(),
    aeIso = now.iso.toUInt(),
    frameTimeNs = now.frameDurationNs.toULong(),
    motionDegS = motionDegPerS,
    oisOn = now.oisOn,
    focalPx = now.focalPx,
    isoMin = now.isoMin.toUInt(),
    exposureMaxNs = now.exposureMaxNs.toULong()
)

/**
 * What was actually done with the rule's [plan]: as planned when frames after the press are
 * allowed ([afterPressOn]) and possible ([manual]); otherwise the ring at the camera's exposure,
 * with the rule's wish kept in the rule's words.
 */
internal fun applied(plan: BurstExposurePlan, afterPressOn: Boolean, manual: Boolean): BurstExposurePlan = when {
    !plan.afterPress -> plan
    !afterPressOn -> ring(plan, "switched off")
    !manual -> ring(plan, "no manual exposure")
    else -> plan
}

private fun ring(plan: BurstExposurePlan, why: String) = plan.copy(
    afterPress = false,
    exposureNs = plan.aeExposureNs,
    iso = plan.aeIso,
    frames = 12u,
    predictedBlurPx = plan.predictedBlurPx * plan.aeExposureNs.toFloat() / plan.exposureNs.toFloat(),
    predictedNoiseRatio = 1f,
    rule = "$why (rule: ${plan.rule}, %.0f ms at ISO %d)".format(Locale.ROOT, plan.exposureNs.toDouble() / NS_PER_MS, plan.iso.toInt())
)

/**
 * One line per burst for the `CalotypeExposure` debug log (#97): where the frames came from, the
 * hand's motion, OIS, the camera's exposure and the chosen one, frames, and the rule's
 * prediction (blur per frame in RAW px, shadow noise relative to the ring), so the coordinator
 * can compare them with the photo's record (docs/tests/burst-exposure.md).
 */
internal fun exposureLine(plan: BurstExposurePlan): String = LINE.format(
    Locale.ROOT,
    if (plan.afterPress) "after_press" else "ring",
    plan.motionDegS?.let { "%.2fdeg/s".format(Locale.ROOT, it) } ?: "?",
    if (plan.oisOn) "on" else "off",
    plan.aeExposureNs.toDouble() / NS_PER_MS,
    plan.aeIso.toInt(),
    plan.exposureNs.toDouble() / NS_PER_MS,
    plan.iso.toInt(),
    plan.frames.toInt(),
    plan.predictedBlurPx,
    plan.predictedNoiseRatio,
    plan.rule
)
