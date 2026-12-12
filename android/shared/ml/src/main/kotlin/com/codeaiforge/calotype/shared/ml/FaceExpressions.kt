// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.ml

import android.content.Context
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin

/** How much a face smiles and has its eyes closed, each 0..1 (MediaPipe Blendshape V2 scores). */
data class Expression(val smile: Float, val eyesClosed: Float)

private const val CROP = 256
private const val XYZ = 3
private const val BYTE_MASK = 0xFF
private const val MAX_BYTE = 255f
private const val CENTRE = 0.5f

/** MediaPipe's face landmarker crop: the box, eyes level, square, 1.5 × its long side. */
private const val CROP_SCALE = 1.5f

/** Face presence logit → probability above which the landmarks are used. */
private const val MIN_PRESENCE = 0.5f

/**
 * The 146 landmarks the expression model reads, in MediaPipe's order (`kLandmarksSubsetIdxs` in
 * mediapipe/tasks/cc/vision/face_landmarker/face_blendshapes_graph.cc).
 */
private val SUBSET =
    intArrayOf(
        0, 1, 4, 5, 6, 7, 8, 10, 13, 14, 17, 21, 33, 37, 39, 40, 46, 52, 53, 54, 55, 58, 61, 63, 65, 66, 67, 70, 78, 80,
        81, 82, 84, 87, 88, 91, 93, 95, 103, 105, 107, 109, 127, 132, 133, 136, 144, 145, 146, 148, 149, 150, 152, 153, 154,
        155, 157, 158, 159, 160, 161, 162, 163, 168, 172, 173, 176, 178, 181, 185, 191, 195, 197, 234, 246, 249, 251, 263,
        267, 269, 270, 276, 282, 283, 284, 285, 288, 291, 293, 295, 296, 297, 300, 308, 310, 311, 312, 314, 317, 318, 321,
        323, 324, 332, 334, 336, 338, 356, 361, 362, 365, 373, 374, 375, 377, 378, 379, 380, 381, 382, 384, 385, 386, 387,
        388, 389, 390, 397, 398, 400, 402, 405, 409, 415, 454, 466, 468, 469, 470, 471, 472, 473, 474, 475, 476, 477
    )

/** Blendshape outputs used, by MediaPipe's index (`kBlendshapeNames`). */
private const val EYE_BLINK_LEFT = 9
private const val EYE_BLINK_RIGHT = 10
private const val MOUTH_SMILE_LEFT = 44
private const val MOUTH_SMILE_RIGHT = 45

/**
 * The square region of an image the landmark model sees for one face, in image pixels: centred
 * on the box, turned by [angle] (radians) so the eyes are level.
 */
internal class FaceCrop(val cx: Float, val cy: Float, val side: Float, val angle: Float) {
    private val c = cos(angle)
    private val s = sin(angle)

    /** Crop pixel (u, v), 0..[CROP], → image pixel. */
    fun toImage(u: Float, v: Float): Pair<Float, Float> {
        val dx = (u / CROP - CENTRE) * side
        val dy = (v / CROP - CENTRE) * side
        return cx + dx * c - dy * s to cy + dx * s + dy * c
    }

    companion object {
        fun of(face: Face, width: Int, height: Int): FaceCrop {
            val w = (face.x1 - face.x0) * width
            val h = (face.y1 - face.y0) * height
            val angle =
                if (face.rightEye != null && face.leftEye != null) {
                    atan2((face.leftEye.second - face.rightEye.second) * height, (face.leftEye.first - face.rightEye.first) * width)
                } else {
                    0f
                }
            return FaceCrop((face.x0 + face.x1) * CENTRE * width, (face.y0 + face.y1) * CENTRE * height, max(w, h) * CROP_SCALE, angle)
        }
    }
}

/** The crop as the landmark model's input: [CROP]² RGB in [0, 1], bilinear, edges clamped. */
internal fun cropTensor(image: RgbImage, crop: FaceCrop): FloatArray {
    val out = FloatArray(CROP * CROP * CHANNELS)
    for (v in 0 until CROP) {
        for (u in 0 until CROP) {
            val (x, y) = crop.toImage(u + CENTRE, v + CENTRE)
            for (ch in 0 until CHANNELS) out[(v * CROP + u) * CHANNELS + ch] = bilinear(image, x - CENTRE, y - CENTRE, ch) / MAX_BYTE
        }
    }
    return out
}

private fun bilinear(image: RgbImage, fx: Float, fy: Float, ch: Int): Float {
    val x = fx.coerceIn(0f, image.width - 1f)
    val y = fy.coerceIn(0f, image.height - 1f)
    val x0 = x.toInt()
    val y0 = y.toInt()
    val x1 = minOf(x0 + 1, image.width - 1)
    val y1 = minOf(y0 + 1, image.height - 1)
    fun at(px: Int, py: Int) = (image.rgb[(py * image.width + px) * CHANNELS + ch].toInt() and BYTE_MASK).toFloat()
    val top = at(x0, y0) + (at(x1, y0) - at(x0, y0)) * (x - x0)
    val bottom = at(x0, y1) + (at(x1, y1) - at(x0, y1)) * (x - x0)
    return top + (bottom - top) * (y - y0)
}

internal const val LANDMARKS_FILE = "face_landmarks_detector.tflite"
internal const val BLENDSHAPES_FILE = "face_blendshapes.tflite"

/** The 478 landmarks (x, y, z; x and y in crop pixels), or null if the model sees no face. */
internal fun landmarks(model: LoadedModel, image: RgbImage, crop: FaceCrop): FloatArray? {
    val out = model.run(cropTensor(image, crop))
    val presence = 1f / (1f + exp(-out[1].readFloat()[0]))
    return if (presence < MIN_PRESENCE) null else out[0].readFloat()
}

/** The expression model's input: the [SUBSET] of [points], in image pixels. */
internal fun landmarkSubset(points: FloatArray, crop: FaceCrop): FloatArray {
    val subset = FloatArray(SUBSET.size * 2)
    SUBSET.forEachIndexed { i, k ->
        val (x, y) = crop.toImage(points[k * XYZ], points[k * XYZ + 1])
        subset[2 * i] = x
        subset[2 * i + 1] = y
    }
    return subset
}

/** The 52 blendshape scores for a [landmarkSubset]. */
internal fun blendshapeScores(model: LoadedModel, subset: FloatArray): FloatArray = model.run(subset)[0].readFloat()

/**
 * Smiling and closed eyes for the faces BlazeFace found (models/face-landmarks and
 * models/face-expressions), for Assist's descriptions only: points and scores, nothing about
 * who someone is. Create and use it on one background thread.
 */
class FaceExpressions(context: Context) : AutoCloseable {
    private val runtime = ModelRuntime(context)
    private val landmarker = runtime.load(LANDMARKS_FILE)
    private val blendshapes = runtime.load(BLENDSHAPES_FILE)

    /** The models' cards with where each one runs. */
    val used: List<Pair<ModelCard, ModelAccelerator>> = cards.zip(listOf(landmarker.accelerator, blendshapes.accelerator))

    /** The face's expression, or null if the landmark model sees no face in the crop. */
    fun of(image: RgbImage, face: Face): Expression? {
        val crop = FaceCrop.of(face, image.width, image.height)
        val points = landmarks(landmarker, image, crop) ?: return null
        val scores = blendshapeScores(blendshapes, landmarkSubset(points, crop))
        return Expression(
            smile = (scores[MOUTH_SMILE_LEFT] + scores[MOUTH_SMILE_RIGHT]) * CENTRE,
            eyesClosed = minOf(scores[EYE_BLINK_LEFT], scores[EYE_BLINK_RIGHT])
        )
    }

    override fun close() {
        landmarker.close()
        blendshapes.close()
        runtime.close()
    }

    companion object {
        /** Version strings from the model cards (models/…/README.md), in the order of [used]. */
        val cards =
            listOf(
                ModelCard("mediapipe-face-mesh-v2", "mediapipe-face-mesh-v2-2022-09-15", "face landmarks (Assist)"),
                ModelCard("mediapipe-blendshape-v2", "mediapipe-blendshape-v2-2022-11-11", "face expressions (Assist)")
            )
    }
}
