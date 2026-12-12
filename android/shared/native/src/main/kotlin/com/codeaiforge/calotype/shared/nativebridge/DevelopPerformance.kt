// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.nativebridge

import android.content.Context
import android.os.Build
import android.os.PerformanceHintManager
import android.os.PowerManager
import android.os.Process
import android.util.Log
import uniffi.calotype_ffi.ThermalReading
import uniffi.calotype_ffi.developThreadIds

/**
 * Android's performance hints (ADPF) around each develop, and the phone's thermal state for its
 * record (#109, ADR-0028). One hint session covers the core's worker threads and the thread that
 * calls develop; it is told the develop budget and, after each develop, how long it took.
 * Only for develops on [CalotypeCore.queue], one at a time.
 */
object DevelopPerformance {
    /** The A/B switch for #109: false develops without a hint session. The thermal state is recorded either way. */
    const val HINTS = true

    /** The develop budget (docs/performance-budgets.md: 12 × 12 MP in ≤ 4.5 s). */
    private const val TARGET_NS = 4_500_000_000L

    /** How far ahead the headroom is forecast: about one develop. */
    private const val FORECAST_S = 5

    private const val TAG = "CalotypeDevelop"
    private const val NS_PER_MS = 1_000_000L

    private var session: PerformanceHintManager.Session? = null
    private var sessionThreads: Set<Int> = emptySet()

    /**
     * Runs [develop], giving it the thermal reading to record, inside the hint session (when
     * [HINTS] is on and the phone supports one), then reports the develop's duration to it.
     */
    @Synchronized
    fun <T> run(context: Context, develop: (ThermalReading) -> T): T {
        val hinted = if (HINTS) session(context) else null
        val thermal = thermal(context, hinted != null)
        val start = System.nanoTime()
        try {
            return develop(thermal)
        } finally {
            val took = System.nanoTime() - start
            hinted?.reportActualWorkDuration(took)
            Log.d(
                TAG,
                "develop: ${took / NS_PER_MS} ms; headroom ${thermal.headroom ?: "unknown"} (in ${FORECAST_S}s), " +
                    "thermal status ${thermal.status}, hint session ${if (hinted != null) "on" else "off"}"
            )
        }
    }

    /** The session for the worker threads and this one; null when the phone offers none. */
    private fun session(context: Context): PerformanceHintManager.Session? {
        val threads = developThreadIds().toSet() + Process.myTid()
        val current = session
        if (threads != sessionThreads || current == null) {
            sessionThreads = threads
            // The queue's thread can change between develops (a pool behind limitedParallelism).
            if (current != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                current.setThreads(threads.toIntArray())
            } else {
                current?.close()
                val manager = context.getSystemService(PerformanceHintManager::class.java)
                session = manager?.createHintSession(threads.toIntArray(), TARGET_NS)
                if (session == null) Log.i(TAG, "develop: no performance hint session on this phone")
            }
        }
        return session
    }

    private fun thermal(context: Context, hinted: Boolean): ThermalReading {
        val power = context.getSystemService(PowerManager::class.java)
        // NaN when the phone does not say or is asked more than about once a second.
        val headroom = power?.getThermalHeadroom(FORECAST_S)?.takeIf { !it.isNaN() }
        return ThermalReading(headroom, FORECAST_S.toUByte(), thermalStatusName(power?.currentThermalStatus), hinted)
    }
}

/** `PowerManager.THERMAL_STATUS_*` by name, as the record gives it. */
internal fun thermalStatusName(status: Int?): String = when (status) {
    PowerManager.THERMAL_STATUS_NONE -> "none"
    PowerManager.THERMAL_STATUS_LIGHT -> "light"
    PowerManager.THERMAL_STATUS_MODERATE -> "moderate"
    PowerManager.THERMAL_STATUS_SEVERE -> "severe"
    PowerManager.THERMAL_STATUS_CRITICAL -> "critical"
    PowerManager.THERMAL_STATUS_EMERGENCY -> "emergency"
    PowerManager.THERMAL_STATUS_SHUTDOWN -> "shutdown"
    else -> "unknown"
}
