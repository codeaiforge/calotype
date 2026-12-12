// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.capturephoto.api

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import org.json.JSONObject

/**
 * The develop's parts as the processing card names them (Figma screen 7), in the pipeline's order:
 * colour (white balance + CCM) is decided before tone.
 */
enum class DevelopPhase(val label: String, val doing: String, val done: String) {
    Align("Align", "Aligning", "Aligned"),
    Merge("Merge", "Merging", "Merged"),
    Colour("Colour", "Colour", "Colour"),
    Tone("Tone", "Tone", "Tone")
}

/** The Redmi's phase ends at M6.1 close, models included (docs/performance-budgets.md), before any develop. */
private val REDMI_PHASE_ENDS = listOf(1_600L, 2_800L, 2_950L, 4_500L)

/** Where each [DevelopPhase] ended in a develop, in ms from its start; the last is the whole develop. */
data class PhaseEnds(val ms: List<Long> = REDMI_PHASE_ENDS) {
    val total: Long get() = ms.last().coerceAtLeast(1)

    companion object {
        /** Steps before "merge" are Align; then Merge; demosaic, white balance and highlights are Colour; the rest Tone. */
        private val colourSteps = setOf("demosaic", "white_balance_ccm", "highlights")

        /** The phase ends of a finished develop: its record's step times, scaled to the measured [developMs]. */
        fun of(recordJson: String, developMs: Long): PhaseEnds {
            val steps = JSONObject(recordJson).getJSONArray("steps")
            val sums = LongArray(DevelopPhase.entries.size)
            var phase = DevelopPhase.Align
            for (i in 0 until steps.length()) {
                val name = steps.getJSONObject(i).getString("name")
                phase =
                    when {
                        name == "merge" -> DevelopPhase.Merge
                        name in colourSteps -> DevelopPhase.Colour
                        phase >= DevelopPhase.Colour -> DevelopPhase.Tone
                        else -> phase
                    }
                sums[phase.ordinal] += steps.getJSONObject(i).getDouble("duration_ms").toLong()
            }
            val recorded = sums.sum().coerceAtLeast(1)
            return PhaseEnds(sums.toList().runningReduce(Long::plus).map { it * developMs.coerceAtLeast(1) / recorded })
        }
    }
}

/**
 * What the after-shutter UI shows for the oldest photo being developed: its [frames], the time so
 * far, its estimated [fraction] and [phase], how many photos are [pending] and its [quick] preview.
 */
data class DevelopProgress(
    val frames: Int,
    val elapsedMs: Long,
    val fraction: Float,
    val phase: DevelopPhase,
    val pending: Int = 1,
    val quick: ImageBitmap? = null
)

/** Never shown complete before the photo is saved: develop reports no progress of its own. */
private const val MAX_SHOWN = 0.95f

/**
 * The progress of [working] at [now] (elapsedRealtime): elapsed time against the last develop's
 * [PhaseEnds], kept on the right side of the one real signal, `merged` (the core asked for the
 * models' findings, which it does after merge and demosaic).
 */
fun progressAt(working: CaptureStatus.Working, now: Long): DevelopProgress {
    val ends = working.expected
    val elapsed = if (working.since == 0L || !working.developing) 0L else (now - working.since).coerceAtLeast(0)
    val estimated = DevelopPhase.entries.firstOrNull { elapsed < ends.ms[it.ordinal] } ?: DevelopPhase.Tone
    val phase = if (working.merged) maxOf(estimated, DevelopPhase.Colour) else minOf(estimated, DevelopPhase.Merge)
    val mergedAt = ends.ms[DevelopPhase.Merge.ordinal]
    val time = if (working.merged) maxOf(elapsed, mergedAt) else minOf(elapsed, mergedAt)
    val fraction = (time.toFloat() / ends.total).coerceIn(0f, MAX_SHOWN)
    return DevelopProgress(working.frames, elapsed, fraction, phase, working.pending, working.quick)
}

private const val TICK_MS = 100L

/**
 * After the shutter (Figma screen 7): the oldest photo's [progress] while photos develop (else
 * null), and whether the next shot [waits] for memory (ADR-0031).
 */
data class AfterShutter(val progress: DevelopProgress?, val waits: Boolean)

/** [AfterShutter] for [capture], its progress ticking while photos develop. */
@Composable
fun rememberAfterShutter(capture: CapturePhoto): AfterShutter {
    val status by capture.status.collectAsStateWithLifecycle()
    val waits by capture.nextShotWaits.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(status is CaptureStatus.Working) {
        while (status is CaptureStatus.Working) {
            now = SystemClock.elapsedRealtime()
            delay(TICK_MS)
        }
    }
    return AfterShutter((status as? CaptureStatus.Working)?.let { progressAt(it, now) }, waits)
}
