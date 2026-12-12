// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.capturephoto.lib

import android.content.Context
import android.util.Log
import com.codeaiforge.calotype.shared.hardware.FreeMemory
import com.codeaiforge.calotype.shared.hardware.freeMemory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * What one develop may need on top of what the app holds: the 700 MB peak native heap budget
 * (docs/performance-budgets.md; measured 524–599 MB on the Redmi since M6.1).
 */
internal const val DEVELOP_RESERVE_MB = 700L

/**
 * Whether another shot may be taken (ADR-0031). The first one always may: nothing of ours is in
 * memory then, so waiting would not free anything. Another one, while [pending] photos develop,
 * only when the system can spare one develop's peak and does not already report low memory.
 */
internal fun nextShotFits(pending: Int, free: FreeMemory): Boolean = pending == 0 || (!free.low && free.headroomMb >= DEVELOP_RESERVE_MB)

private const val TAG = "CalotypeCapture"
private const val POLL_MS = 500L

/** Applies [nextShotFits] at the shutter and, while photos are pending, every [POLL_MS]. */
internal class NextShotGate(private val context: Context) {
    private val mutableWaits = MutableStateFlow(false)

    /** True while another shot has to wait for memory. */
    val waits: StateFlow<Boolean> = mutableWaits.asStateFlow()

    /** Whether a shot fits now, with [pending] photos developing; logs when it starts to wait. */
    fun fits(pending: Int): Boolean {
        val free = freeMemory(context)
        val fits = nextShotFits(pending, free)
        if (!fits && !mutableWaits.value) {
            Log.w(TAG, "capture: next shot waits for memory (${free.headroomMb} MB to spare, a develop needs $DEVELOP_RESERVE_MB MB)")
        }
        mutableWaits.value = !fits
        return fits
    }

    /** Keeps [waits] current while [pending] is above zero; call when the first photo is taken. */
    fun watch(scope: CoroutineScope, pending: () -> Int) {
        scope.launch {
            while (pending() > 0) {
                fits(pending())
                delay(POLL_MS)
            }
            mutableWaits.value = false
        }
    }
}
