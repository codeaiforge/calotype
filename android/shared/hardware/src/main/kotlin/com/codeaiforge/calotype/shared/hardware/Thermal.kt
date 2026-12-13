// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.hardware

import android.content.Context
import android.os.PowerManager

/** The ring's capacity, and so the most frames a shot can have (docs/architecture/overview.md §5.2). */
const val FULL_FRAMES = 12

/** Fewer frames than this merge too little to be worth a shot (the shutter needs this many ready). */
const val FEWEST_FRAMES = 4

private const val MODERATE_FRAMES = 8
private const val SEVERE_FRAMES = 6

/**
 * The frames a shot may use at a thermal status (`PowerManager.THERMAL_STATUS_*`), ADR-0039. A
 * develop's GPU and CPU work grows with the frame count, so a hot phone takes fewer frames:
 * none or light = [FULL_FRAMES], moderate = 8, severe = 6, critical and worse = [FEWEST_FRAMES].
 * Unknown (negative) statuses count as none.
 */
fun framesForThermalStatus(status: Int): Int = when {
    status < PowerManager.THERMAL_STATUS_MODERATE -> FULL_FRAMES
    status == PowerManager.THERMAL_STATUS_MODERATE -> MODERATE_FRAMES
    status == PowerManager.THERMAL_STATUS_SEVERE -> SEVERE_FRAMES
    else -> FEWEST_FRAMES
}

/** The phone's thermal status now (`PowerManager.THERMAL_STATUS_*`); none if it does not say. */
fun thermalStatus(context: Context): Int =
    context.getSystemService(PowerManager::class.java)?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE

/** Calls [onChange] with each new thermal status until the returned function is called. */
fun onThermalStatus(context: Context, onChange: (Int) -> Unit): () -> Unit {
    val power = context.getSystemService(PowerManager::class.java) ?: return {}
    val listener = PowerManager.OnThermalStatusChangedListener(onChange)
    power.addThermalStatusListener(listener)
    return { power.removeThermalStatusListener(listener) }
}
