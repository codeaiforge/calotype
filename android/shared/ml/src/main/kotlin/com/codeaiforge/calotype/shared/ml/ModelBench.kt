// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.ml

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.SystemClock
import android.util.Log
import java.io.File

private const val TAG = "CalotypeModelBench"

/** Created with `adb shell run-as <package> touch files/ml-bench` (debuggable builds only). */
private const val MARKER = "ml-bench"
private const val WARM_RUNS = 20
private const val NS_PER_MS = 1e6

/**
 * Debug builds only: every model on every accelerator, on one real preview, timed cold and warm,
 * with its output compared to the GPU's (ADR-0027, docs/tests/model-accelerators.md). Runs once
 * per process when the marker file exists; logs under [TAG], changes nothing else.
 */
internal object ModelBench {
    @Volatile
    private var done = false

    /** True once per process, in a debuggable build with the marker file. */
    @Synchronized
    fun wanted(context: Context): Boolean {
        if (done || context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return false
        done = File(context.filesDir, MARKER).exists()
        return done
    }

    fun run(context: Context, image: RgbImage) {
        Log.i(TAG, "bench on a ${image.width}x${image.height} preview, $WARM_RUNS warm runs per model and accelerator")
        ModelRuntime(context).use { runtime ->
            val masks = measure(runtime, SEGMENTER_FILE) { segment(it, image).first }
            compare(SEGMENTER_FILE, masks, "mask IoU") { gpu, other -> maskIou(gpu, other) }

            val faces = measure(runtime, DETECTOR_FILE) { detectFaces(it, image) }
            compare(DETECTOR_FILE, faces, "face box IoU") { gpu, other -> faceIou(gpu, other) }

            val face = faces[ModelAccelerator.GPU]?.firstOrNull()
            if (face == null) {
                Log.i(TAG, "no face found on the GPU: landmarks and expressions not benchmarked")
                return
            }
            val crop = FaceCrop.of(face, image.width, image.height)
            val points = measure(runtime, LANDMARKS_FILE) { landmarks(it, image, crop) ?: FloatArray(0) }
            compare(LANDMARKS_FILE, points, "mean landmark error (px of the 256 px crop)") { gpu, other ->
                if (gpu.isEmpty() || other.size != gpu.size) Float.NaN else meanPointError(gpu, other)
            }

            val reference = points[ModelAccelerator.GPU]?.takeIf { it.isNotEmpty() } ?: return
            val subset = landmarkSubset(reference, crop)
            val scores = measure(runtime, BLENDSHAPES_FILE) { blendshapeScores(it, subset) }
            compare(BLENDSHAPES_FILE, scores, "max score difference") { gpu, other -> maxAbsDiff(gpu, other) }
        }
    }

    /** [block] on each accelerator: compile, first and warm timings logged; the outputs returned. */
    private fun <T> measure(runtime: ModelRuntime, file: String, block: (LoadedModel) -> T): Map<ModelAccelerator, T> {
        val outputs = mutableMapOf<ModelAccelerator, T>()
        for (accelerator in ModelAccelerator.entries) {
            val start = SystemClock.elapsedRealtimeNanos()
            val model =
                try {
                    runtime.loadOn(file, accelerator)
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception
                ) {
                    Log.i(TAG, "$file ${accelerator.label}: unavailable (${e.message})")
                    continue
                }
            model.use {
                val compiled = SystemClock.elapsedRealtimeNanos()
                outputs[accelerator] = block(it)
                val first = SystemClock.elapsedRealtimeNanos()
                val wall = DoubleArray(WARM_RUNS)
                val native = DoubleArray(WARM_RUNS)
                for (i in 0 until WARM_RUNS) {
                    val t = SystemClock.elapsedRealtimeNanos()
                    block(it)
                    wall[i] = (SystemClock.elapsedRealtimeNanos() - t) / NS_PER_MS
                    native[i] = it.lastInferenceNs / NS_PER_MS
                }
                wall.sort()
                native.sort()
                Log.i(
                    TAG,
                    "$file ${accelerator.label}: cold %.1f ms (compile + run on zeros %.1f, first real run %.1f); ".format(
                        (first - start) / NS_PER_MS,
                        (compiled - start) / NS_PER_MS,
                        (first - compiled) / NS_PER_MS
                    ) +
                        "warm median %.2f ms (min %.2f; inference alone median %.2f ms)".format(
                            wall[WARM_RUNS / 2],
                            wall[0],
                            native[WARM_RUNS / 2]
                        )
                )
            }
        }
        return outputs
    }

    private fun <T> compare(file: String, outputs: Map<ModelAccelerator, T>, metric: String, parity: (T, T) -> Float) {
        val gpu = outputs[ModelAccelerator.GPU]
        if (gpu == null) {
            Log.i(TAG, "$file: no GPU output to compare with")
            return
        }
        for ((accelerator, output) in outputs) {
            if (accelerator == ModelAccelerator.GPU) continue
            Log.i(TAG, "$file ${accelerator.label} vs gpu: $metric %.4f".format(parity(gpu, output)))
        }
    }
}
