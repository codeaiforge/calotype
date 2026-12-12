// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.hardware

import android.app.ActivityManager
import android.content.Context

/**
 * The system's memory right now. Not part of the [Hardware] snapshot, which is fixed per process:
 * the capture queue asks this before taking another shot (ADR-0031).
 */
data class FreeMemory(
    /** ActivityManager.MemoryInfo.availMem in MB. */
    val availableMb: Long,
    /** ActivityManager.MemoryInfo.threshold in MB: below it the system starts killing apps. */
    val thresholdMb: Long,
    /** The system already reports low memory. */
    val low: Boolean
) {
    /** What can still be allocated before the system starts reclaiming memory. */
    val headroomMb: Long get() = availableMb - thresholdMb
}

/** The system's free memory now; a read-only query, cheap enough to ask every few hundred ms. */
fun freeMemory(context: Context): FreeMemory {
    val info = ActivityManager.MemoryInfo()
    context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(info)
    return FreeMemory(info.availMem / BYTES_PER_MB, info.threshold / BYTES_PER_MB, info.lowMemory)
}
