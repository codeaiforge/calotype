// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.capturephoto.lib

import android.util.Log
import com.codeaiforge.calotype.shared.camera.CameraController
import com.codeaiforge.calotype.shared.camera.ExposureNow
import java.util.Locale
import kotlin.math.abs
import uniffi.calotype_ffi.BurstExposurePlan
import uniffi.calotype_ffi.ExposureScene
import uniffi.calotype_ffi.nightTripodDegS
import uniffi.calotype_ffi.planBurstExposure

private const val NS_PER_MS = 1e6

/** The frames' exposure and ISO match the plan within this share. */
private const val MATCH = 0.02

private const val LINE =
    "burst source=%s motion=%s ois=%s ae=%.1fms/ISO%d chosen=%.1fms/ISO%d frames=%d blur_px=%.1f noise=%.2f rule=%s"

/** Night decides tripod or handheld from the last second's motion (#76). */
private const val NIGHT_MOTION_WINDOW_NS = 1_000_000_000L

/** Above the core's tripod limit by this much: a re-plan after the settle wait ran out is handheld. */
private const val NIGHT_NOT_STILL_MARGIN = 0.01f

/**
 * The frames' exposure for this shot (#97, ADR-0035): the camera's own, or longer frames after
 * the press when it is dim and the hand steady, as [applied] allows. [night] uses Night's limits
 * (#76), the switch aside; [handheld] re-plans one that did not settle. Null before the camera
 * reported a frame.
 */
internal fun planExposure(
    camera: CameraController,
    afterPressOn: Boolean,
    night: Boolean = false,
    handheld: Boolean = false
): BurstExposurePlan? {
    val now = camera.exposureNow() ?: return null
    val motion = if (night) camera.motionDegPerS(NIGHT_MOTION_WINDOW_NS) else camera.motionDegPerS()
    val scene = sceneOf(now, if (handheld) motion?.coerceAtLeast(nightTripodDegS() + NIGHT_NOT_STILL_MARGIN) else motion, night)
    val plan =
        runCatching { planBurstExposure(scene) }
            .onFailure { Log.w("CalotypeCapture", "exposure rule failed", it) }
            .getOrNull() ?: return null
    return applied(if (handheld) settleRanOut(plan, motion) else plan, afterPressOn || night, now.manual)
}

/**
 * A handheld re-plan after the settle wait ran out ([plan] made with the motion floored just
 * above the tripod limit): the record keeps the [measured] motion and its blur, and says why.
 */
internal fun settleRanOut(plan: BurstExposurePlan, measured: Float?): BurstExposurePlan {
    val floored = plan.motionDegS
    val blur = if (measured != null && floored != null && floored > 0f) plan.predictedBlurPx * measured / floored else plan.predictedBlurPx
    return plan.copy(motionDegS = measured, predictedBlurPx = blur, rule = "${plan.rule}; the settle wait ran out")
}

/** The rule's input from the camera's state and the hand's motion (deg/s, null without a gyroscope). */
internal fun sceneOf(now: ExposureNow, motionDegPerS: Float?, night: Boolean = false) = ExposureScene(
    aeExposureNs = now.exposureNs.toULong(),
    aeIso = now.iso.toUInt(),
    // Unknown frame time: the rule cannot tell the exposure is capped by it, so not dim.
    frameTimeNs = (now.frameDurationNs ?: Long.MAX_VALUE).toULong(),
    motionDegS = motionDegPerS,
    oisOn = now.oisOn,
    focalPx = now.focalPx,
    isoMin = now.isoMin.toUInt(),
    exposureMaxNs = now.exposureMaxNs.toULong(),
    night = night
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
    // The ring's own frames: nothing to settle for.
    tripod = false,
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

/**
 * What the frames actually were, from their capture results (#97): [plan] with the median
 * exposure and ISO and the number of frames, and a note in the rule when they differ from the
 * plan by more than 2 % or fewer frames arrived. The record keeps this, not the wish.
 */
internal fun measured(plan: BurstExposurePlan, exposuresNs: List<Long?>, isos: List<Int?>): BurstExposurePlan {
    val e = exposuresNs.filterNotNull().sorted()
    val i = isos.filterNotNull().sorted()
    val exposure = e.getOrNull(e.size / 2)?.toULong()
    val iso = i.getOrNull(i.size / 2)?.toUInt()
    val notes = mutableListOf<String>()
    if (exposure == null || iso == null) {
        notes += "frames' exposure unknown"
    } else if (off(exposure.toDouble(), plan.exposureNs.toDouble()) || off(iso.toDouble(), plan.iso.toDouble())) {
        notes += "got %.1f ms at ISO %d".format(Locale.ROOT, exposure.toDouble() / NS_PER_MS, iso.toInt())
    }
    if (exposuresNs.size < plan.frames.toInt()) notes += "got ${exposuresNs.size} of ${plan.frames} frames"
    return plan.copy(
        exposureNs = exposure ?: plan.exposureNs,
        iso = iso ?: plan.iso,
        frames = exposuresNs.size.coerceAtMost(UByte.MAX_VALUE.toInt()).toUByte(),
        rule = if (notes.isEmpty()) plan.rule else "${plan.rule}; differs from the plan: ${notes.joinToString()}"
    )
}

private fun off(actual: Double, planned: Double) = planned <= 0.0 || abs(actual - planned) / planned > MATCH
