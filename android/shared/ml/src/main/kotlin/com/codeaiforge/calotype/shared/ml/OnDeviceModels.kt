// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.ml

import android.content.Context
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.Environment

/** What the models found: a skin probability mask covering the whole image, and faces. */
class Analysis(val skinWidth: Int, val skinHeight: Int, val skin: FloatArray, val faces: List<Face>)

/** A model as its card in models/ names it, for the processing record. */
data class ModelCard(val name: String, val version: String, val purpose: String)

/**
 * The on-device models (models/README.md), run through LiteRT on the GPU with a CPU fallback;
 * NNAPI is not used. Masks and boxes only (ADR-0008). Compiled once, then reused: create it on a
 * background thread and call [analyse] from that same thread.
 */
class OnDeviceModels(context: Context) : AutoCloseable {
    private val env = Environment.create()
    private val options = CompiledModel.Options(Accelerator.GPU, Accelerator.CPU)
    private val segmenter = CompiledModel.create(context.assets, SEGMENTER_FILE, options, env)
    private val detector = CompiledModel.create(context.assets, DETECTOR_FILE, options, env)
    private val segIn = segmenter.createInputBuffers()
    private val segOut = segmenter.createOutputBuffers()
    private val detIn = detector.createInputBuffers()
    private val detOut = detector.createOutputBuffers()

    fun analyse(image: RgbImage): Analysis {
        val (segTensor, _) = toTensor(image, SEGMENTER_INPUT, letterbox = false)
        segIn[0].writeFloat(segTensor)
        segmenter.run(segIn, segOut)
        val probs = segOut[0].readFloat()
        // Classes: 0 background, 1 hair, 2 body skin, 3 face skin, 4 clothes, 5 others.
        val skin = FloatArray(SEGMENTER_INPUT * SEGMENTER_INPUT) { i -> probs[i * CLASSES + BODY_SKIN] + probs[i * CLASSES + FACE_SKIN] }

        val (detTensor, placement) = toTensor(image, BlazeFaceShortRange.INPUT, letterbox = true)
        detIn[0].writeFloat(detTensor)
        detector.run(detIn, detOut)
        // Outputs: regressors [1, 896, 16], then classificators [1, 896, 1].
        val faces = decodeFaces(detOut[0].readFloat(), detOut[1].readFloat(), placement)
        return Analysis(SEGMENTER_INPUT, SEGMENTER_INPUT, skin, faces)
    }

    override fun close() {
        (segIn + segOut + detIn + detOut).forEach { it.close() }
        segmenter.close()
        detector.close()
        env.close()
    }

    companion object {
        private const val SEGMENTER_FILE = "selfie_multiclass_256x256.tflite"
        private const val DETECTOR_FILE = "blaze_face_short_range.tflite"
        private const val SEGMENTER_INPUT = 256
        private const val CLASSES = 6
        private const val BODY_SKIN = 2
        private const val FACE_SKIN = 3

        /** Version strings from the model cards (models/…/README.md). */
        val cards =
            listOf(
                ModelCard("mediapipe-selfie-multiclass-256", "mediapipe-selfie-multiclass-256-2023-05-10", "segmentation"),
                ModelCard("mediapipe-blazeface-short-range", "mediapipe-blazeface-short-range-2021-06-09", "faces")
            )
    }
}
