// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.capturephoto.lib

import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

private const val NS_PER_MS = 1e6

/**
 * One line per burst for the `CalotypeBlur` debug log (#100): the photo, ISO, exposure, OIS frames,
 * reference, then per frame `index:ms before shutter:predicted blur px:sharpness:state`, state `R`
 * reference, `M` merged, `D` dropped as blurred, `-` not used. The data to measure the blur threshold
 * from on handheld bursts (docs/tests/gyro-blur.md). Unknown values are `?`.
 */
internal fun blurLine(photo: String, record: JSONObject, beforeShutterMs: List<Double>?): String {
    val steps = record.getJSONArray("steps")
    val selection =
        (0 until steps.length()).map(steps::getJSONObject).firstOrNull { it.getString("name") == "reference_selection" }
            ?.getJSONObject("params")
    val n = record.optInt("frames_captured")
    fun ints(name: String) = selection?.optJSONArray(name)?.let { a -> (0 until a.length()).map(a::getInt).toSet() }.orEmpty()
    fun value(a: JSONArray?, i: Int) = if (a == null || i >= a.length() || a.isNull(i)) "?" else "%.3f".format(Locale.ROOT, a.getDouble(i))
    val reference = selection?.optInt("reference_index", -1) ?: 0
    val merged = ints("merged_frames")
    val dropped = ints("dropped_frames")
    val frames = (0 until n).joinToString(" ") { i ->
        val state = role(i, reference, dropped, merged)
        val age = beforeShutterMs?.getOrNull(i)?.let { "%.0f".format(Locale.ROOT, it) } ?: "?"
        "$i:$age:${value(selection?.optJSONArray("predicted_blur_px"), i)}:${value(selection?.optJSONArray("sharpness"), i)}:$state"
    }
    return "burst $photo iso=${record.optInt(
        "iso"
    )} exposure_ms=${"%.2f".format(Locale.ROOT, record.optLong("exposure_ns") / NS_PER_MS)} " +
        "ois_frames=${record.opt("ois_frames") ?: "?"} reference=$reference frames $frames"
}

/** R reference, D dropped as blurred, M merged, - not used. */
private fun role(i: Int, reference: Int, dropped: Set<Int>, merged: Set<Int>) = when (i) {
    reference -> "R"
    in dropped -> "D"
    in merged -> "M"
    else -> "-"
}
