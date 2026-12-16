// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.ml

import android.content.Context

/** What the models found: skin and person probability masks covering the whole image, and faces. */
class Analysis(val skinWidth: Int, val skinHeight: Int, val skin: FloatArray, val person: FloatArray, val faces: List<Face>)

/** A model as its card in models/ names it, for the processing record. */
data class ModelCard(val name: String, val version: String, val purpose: String)

internal const val SEGMENTER_FILE = "selfie_multiclass_256x256.tflite"
internal const val DETECTOR_FILE = "blaze_face_short_range.tflite"
internal const val SEGMENTER_INPUT = 256

/** The segmenter's skin and person masks for [image], [SEGMENTER_INPUT]² (stretched, not letterboxed). */
internal fun segment(model: LoadedModel, image: RgbImage): Pair<FloatArray, FloatArray> =
    masksFromLogits(model.run(toTensor(image, SEGMENTER_INPUT, letterbox = false).first)[0].readFloat())

/** The faces BlazeFace finds in [image]. */
internal fun detectFaces(model: LoadedModel, image: RgbImage): List<Face> {
    val (tensor, placement) = toTensor(image, BlazeFaceShortRange.INPUT, letterbox = true)
    val out = model.run(tensor)
    // Outputs: regressors [1, 896, 16], then classificators [1, 896, 1].
    return decodeFaces(out[0].readFloat(), out[1].readFloat(), placement)
}

/**
 * The on-device models (models/README.md), run through LiteRT on [PREFERRED_ACCELERATOR] with
 * the fallbacks of [fallbackChain] (ADR-0027); NNAPI is not used. Masks and boxes only
 * (ADR-0008). Compiled once, then reused: create it on a background thread and call [analyse]
 * from that same thread.
 */
class OnDeviceModels(context: Context) : AutoCloseable {
    private val runtime = ModelRuntime(context)
    private val segmenter = runtime.load(SEGMENTER_FILE)
    private val detector = runtime.load(DETECTOR_FILE)

    /** The models' cards with where each one runs, for the processing record. */
    val used: List<Pair<ModelCard, ModelAccelerator>> = cards.zip(listOf(segmenter.accelerator, detector.accelerator))

    fun analyse(image: RgbImage): Analysis {
        val (skin, person) = segment(segmenter, image)
        return Analysis(SEGMENTER_INPUT, SEGMENTER_INPUT, skin, person, faces(image))
    }

    /** The face detector alone (about 17 ms), for the per-frame eye check ahead of the segmenter. */
    fun faces(image: RgbImage): List<Face> = detectFaces(detector, image)

    override fun close() {
        segmenter.close()
        detector.close()
        runtime.close()
    }

    companion object {
        /** Version strings from the model cards (models/…/README.md), in the order of [used]. */
        val cards =
            listOf(
                ModelCard("mediapipe-selfie-multiclass-256", "mediapipe-selfie-multiclass-256-2023-05-10", "segmentation"),
                ModelCard("mediapipe-blazeface-short-range", "mediapipe-blazeface-short-range-2021-06-09", "faces")
            )
    }
}
