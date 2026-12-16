// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.entities.processingrecord.api

import org.json.JSONObject

/**
 * What a photo's ProcessingRecord (ADR-0008, written by the Rust core) says, in the words the
 * review screen and the record sheet use. Everything here is read from the record; nothing is
 * claimed that the record does not show.
 */
data class RecordSummary(
    val framesCaptured: Int,
    val framesMerged: Int,
    val exposureNs: Long,
    val iso: Int,
    /** Sum of the steps' times. */
    val processingMs: Double,
    /** White balance from a learned model (M8) rather than the camera's own estimate. */
    val learnedWhiteBalance: Boolean,
    /** The global tone curve, until segmentation-aware tone (M8) replaces it. */
    val globalTone: Boolean,
    /** Always false: the pipeline never generates content. */
    val generative: Boolean,
    /** The frame the others were aligned to, for the single-frame comparison. */
    val referenceIndex: Int,
    /** Content Credentials attached (ADR-0010); null if the photo was saved unsigned. */
    val credentials: Credentials? = null,
    /** The reference was chosen by the face's sharpness and open eyes (#129), so re-develop asks for them too. */
    val faceReference: Boolean = false,
    /** The viewfinder zoom the photo was cropped to ("crop" step); 1 for the whole frame. */
    val cropZoom: Float = 1f,
    /**
     * Why the frames could not be combined ("merge_fallback" step, #83): the photo is the
     * sharpest single frame. Null when the burst was developed together.
     */
    val mergeFailed: String? = null,
    /** The f-number of the portrait look ("portrait" step, #78); null when none was asked for. */
    val portraitFLook: Float? = null,
    /** Whether the blur was applied; null when the record has no portrait step. */
    val portraitApplied: Boolean? = null,
    /** Why it was not applied ("no person found", "no person mask"); null when applied. */
    val portraitReason: String? = null
) {
    /** [strongBox]: the signing key lives in a dedicated security chip. */
    data class Credentials(val strongBox: Boolean)

    companion object {
        /** Null when the text is not a record this app understands. */
        fun parse(json: String): RecordSummary? = runCatching {
            val o = JSONObject(json)
            val steps = o.getJSONArray("steps")
            val byName = (0 until steps.length()).map(steps::getJSONObject).associateBy { it.getString("name") }
            fun params(step: String) = byName[step]?.optJSONObject("params")
            RecordSummary(
                framesCaptured = o.getInt("frames_captured"),
                framesMerged = o.getInt("frames_merged"),
                exposureNs = o.getLong("exposure_ns"),
                iso = o.getInt("iso"),
                processingMs = byName.values.sumOf { it.getDouble("duration_ms") },
                learnedWhiteBalance = params("white_balance_ccm")?.optString("illuminant_source") == "ml",
                globalTone = "tone_global" in byName,
                generative = o.getBoolean("generative"),
                referenceIndex = (params("reference_selection") ?: params("merge_fallback"))?.optInt("reference_index") ?: 0,
                credentials = o.optJSONObject("content_credentials")?.let { Credentials(it.getBoolean("strong_box")) },
                faceReference = params("reference_selection")?.optString("sharpness_region") == "face",
                cropZoom = params("crop")?.optDouble("zoom", 1.0)?.toFloat() ?: 1f,
                mergeFailed = params("merge_fallback")?.optString("reason"),
                portraitFLook = params("portrait")?.takeIf { it.has("f_look") }?.getDouble("f_look")?.toFloat(),
                portraitApplied = params("portrait")?.takeIf { it.has("applied") }?.getBoolean("applied"),
                portraitReason = params("portrait")?.optString("reason")?.takeIf { it.isNotEmpty() }
            )
        }.getOrNull()
    }
}

private const val NS_PER_S = 1e9

/** From here on exposures read as seconds ("0.5 s") rather than fractions. */
private const val LONG_EXPOSURE_S = 0.5

/** "1/120 s", or "0.5 s" for long exposures. */
fun RecordSummary.shutterText(): String {
    val s = exposureNs / NS_PER_S
    return if (s >= LONG_EXPOSURE_S || s <= 0.0) "%.1f s".format(s) else "1/${Math.round(1 / s)} s"
}

/** "12 RAW", or "1 of 9 (merge failed)" when the frames could not be combined (#83). */
fun RecordSummary.framesMergedText(): String =
    if (mergeFailed != null) "$framesMerged of $framesCaptured (merge failed)" else "$framesMerged RAW"

/**
 * Why the frames could not be combined, for people: the record holds only the failure's class
 * ("mismatched_frames", "models", "internal"); null when they were combined.
 */
fun RecordSummary.mergeFailedText(): String? = when (mergeFailed) {
    null -> null
    "mismatched_frames" -> "The camera changed mode during the burst, so the frames did not match."
    "models" -> "The on-device models gave results the develop could not use."
    else -> "An internal error stopped the merge."
}

/** "4.2 s on device" */
fun RecordSummary.processingText(): String = "%.1f s on device".format(processingMs / MS_PER_S)

private const val MS_PER_S = 1000.0

/** Settings › Honesty › "Show what was done to each photo" (shared/config flag, on by default). */
const val SHOW_RECORD_FLAG = "show_record"
