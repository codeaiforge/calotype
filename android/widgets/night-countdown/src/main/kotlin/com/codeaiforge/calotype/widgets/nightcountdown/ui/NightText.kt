// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.widgets.nightcountdown.ui

import com.codeaiforge.calotype.features.capturephoto.api.NightState
import java.util.Locale
import uniffi.calotype_ffi.BurstExposurePlan

private const val MS_PER_S = 1_000L
private const val NS_PER_MS = 1_000_000L
private const val NS_PER_S = 1e9

/** Night's words (#76, Figma 4:149): the pill, the chips' values, whole seconds. */
internal fun wholeSeconds(ms: Long) = (ms + MS_PER_S / 2) / MS_PER_S

internal fun pill(state: NightState): String? = when (state) {
    is NightState.Idle -> state.plan?.let(::regime)
    NightState.Settling -> "Settling…"
    is NightState.Exposing -> regime(state.plan)
    NightState.Done -> "Night photo taken"
    is NightState.Stopped -> if (state.kept > 0) "Stopped · ${state.kept} frames kept" else "Stopped · nothing kept"
    is NightState.Failed -> state.message
}

/** What TalkBack hears while a shot runs; null while idle (the plan changes with the hand). */
internal fun announcement(state: NightState): String? = when (state) {
    NightState.Settling -> "Night photo, settling, keep still"
    is NightState.Exposing -> "Night photo, ${wholeSeconds(state.totalMs)} seconds, keep still"
    NightState.Done, is NightState.Stopped, is NightState.Failed -> pill(state)
    is NightState.Idle -> null
}

/** Where the phone is, as the rule read it, and how long the frames take in all. */
internal fun regime(plan: BurstExposurePlan): String {
    val seconds = wholeSeconds(plan.exposureNs.toLong() * plan.frames.toLong() / NS_PER_MS)
    return "${if (plan.tripod) "On a surface" else "Handheld"} · $seconds s"
}

internal fun exposure(plan: BurstExposurePlan): String {
    val ns = plan.exposureNs.toLong()
    return if (ns >= NS_PER_S) "%.1f s".format(Locale.ROOT, ns / NS_PER_S) else "${ns / NS_PER_MS} ms"
}

internal fun planOf(state: NightState): BurstExposurePlan? = when (state) {
    is NightState.Idle -> state.plan
    is NightState.Exposing -> state.plan
    else -> null
}
