// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.ml

import android.content.Context
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.CompletableFuture
import uniffi.calotype_ffi.CopiedFrames
import uniffi.calotype_ffi.FaceRect
import uniffi.calotype_ffi.FrameFaceScores
import uniffi.calotype_ffi.MlInputs
import uniffi.calotype_ffi.MlSource
import uniffi.calotype_ffi.ModelInfo

private const val TAG = "CalotypeModels"

/** Longer side of the models' preview, in px: above both inputs (256 and 128). */
private const val PREVIEW_SIDE = 512u
private const val HALF = 0.5f

/** Longer side of each frame's face crop, in px: the eye model's input. */
private const val FACE_SIDE = 256u

/**
 * The on-device models, shared by capture, re-develop and Assist: compiled once per process
 * (seconds the first time) and run by one caller at a time.
 */
object FrameModels {
    private val lock = Any()
    private var compiled: OnDeviceModels? = null

    private fun models(context: Context) = compiled ?: OnDeviceModels(context.applicationContext).also { compiled = it }

    private var expressions: FaceExpressions? = null

    /** Faces (and the skin mask) in one upright image, for Assist; same models and lock as photos. */
    fun analyse(context: Context, image: RgbImage): Analysis = synchronized(lock) { models(context).analyse(image) }

    /**
     * Each face's expression (models/face-landmarks, models/face-expressions), compiled on first
     * use; null for a face the landmark model does not confirm.
     */
    fun expressions(context: Context, image: RgbImage, faces: List<Face>): List<Expression?> = synchronized(lock) {
        faces.map { expressionModel(context).of(image, it) }
    }

    private fun expressionModel(context: Context) = expressions ?: FaceExpressions(context.applicationContext).also { expressions = it }

    /** Compiles the models ahead of the first photo; failures are logged and retried later. */
    fun warmUp(context: Context) = synchronized(lock) {
        runCatching { models(context) }.onFailure { Log.w(TAG, "model warm-up failed", it) }
        // The eye model too: selfies need it before alignment (#129).
        runCatching { expressionModel(context) }.onFailure { Log.w(TAG, "eye model warm-up failed", it) }
        Unit
    }

    /**
     * [analyse] started now on a background thread; develop asks for the result after merge, so
     * the models (GPU) run while the frames are aligned (CPU) instead of before (#93).
     */
    fun analyseLater(context: Context, frames: CopiedFrames, rotation: UShort, eyes: Boolean = false): MlSource {
        // Eyes first (the reference is chosen before merge), then the segmenter (needed after it).
        val faces = CompletableFuture.supplyAsync { if (eyes) frameFaces(context, frames, rotation) else null }
        val found = faces.handleAsync { _, _ -> analyse(context, frames, rotation) }
        return object : MlSource {
            override fun get(): MlInputs? = found.join()

            override fun frameFaces(): FrameFaceScores? = faces.join()
        }
    }

    /**
     * The largest face in frame 0's preview and how closed its eyes are in each frame (#129), so
     * develop picks an open-eyed, face-sharp reference. Null without a face or on any failure.
     */
    fun frameFaces(context: Context, frames: CopiedFrames, rotation: UShort): FrameFaceScores? = try {
        val start = SystemClock.elapsedRealtime()
        val preview = frames.preview(PREVIEW_SIDE, rotation)
        val image = RgbImage(preview.width.toInt(), preview.height.toInt(), preview.rgb)
        val face = synchronized(lock) { mainFace(models(context).faces(image)) }
        val found = SystemClock.elapsedRealtime()
        face?.let {
            val region = cropRegion(it)
            val inside = inCrop(it, region)
            val crops = frames.facePreviews(FaceRect(region.x0, region.y0, region.x1, region.y1, it.score), FACE_SIDE, rotation)
            val cut = SystemClock.elapsedRealtime()
            // Only the steadiest frames come cropped (core EYE_FRAMES); the rest stay unscored.
            val closed = crops.map { crop ->
                crop?.let {
                    val image = RgbImage(it.width.toInt(), it.height.toInt(), it.rgb)
                    expressions(context, image, listOf(inside)).single()?.eyesClosed
                }
            }
            val shown = closed.map { c -> c?.let { "%.2f".format(it) } }
            val end = SystemClock.elapsedRealtime()
            Log.i(TAG, "eyes closed per frame $shown in ${end - start} ms (face ${found - start}, crops ${cut - found}, eyes ${end - cut})")
            FrameFaceScores(FaceRect(it.x0, it.y0, it.x1, it.y1, it.score), closed)
        }
    } catch (
        @Suppress("TooGenericExceptionCaught") e: Exception
    ) {
        Log.w(TAG, "per-frame eye check failed; choosing the reference without it", e)
        null
    }

    /**
     * Runs the models (models/README.md) on a small upright preview of [frames]. Any failure only
     * costs the skin- and face-aware processing: null, and the photo develops without it.
     */
    fun analyse(context: Context, frames: CopiedFrames, rotation: UShort): MlInputs? = try {
        val start = SystemClock.elapsedRealtime()
        val preview = frames.preview(PREVIEW_SIDE, rotation)
        val image = RgbImage(preview.width.toInt(), preview.height.toInt(), preview.rgb)
        val (found, used) = synchronized(lock) { models(context).let { it.analyse(image) to it.used } }
        Log.i(
            TAG,
            "models found ${found.faces.size} faces (scores ${found.faces.map { "%.2f".format(it.score) }}) in " +
                "${SystemClock.elapsedRealtime() - start} ms on ${used.map { it.second.label }}; " +
                "skin max %.2f, share > 0.5 %.3f".format(found.skin.max(), found.skin.count { it > HALF }.toFloat() / found.skin.size)
        )
        // Debug builds with the marker file only: after this photo, compare the accelerators (ADR-0027).
        if (ModelBench.wanted(context)) {
            CompletableFuture.runAsync {
                synchronized(lock) {
                    runCatching { ModelBench.run(context.applicationContext, image) }.onFailure { Log.w(TAG, "model bench failed", it) }
                }
            }
        }
        MlInputs(
            skinWidth = found.skinWidth.toUInt(),
            skinHeight = found.skinHeight.toUInt(),
            skin = found.skin.toList(),
            person = found.person.toList(),
            faces = found.faces.map { FaceRect(it.x0, it.y0, it.x1, it.y1, it.score) },
            models = used.map { (card, accelerator) -> ModelInfo(card.name, card.version, recordedPurpose(card.purpose, accelerator)) }
        )
    } catch (
        @Suppress("TooGenericExceptionCaught") e: Exception
    ) {
        Log.w(TAG, "on-device models failed; developing without them", e)
        null
    }
}
