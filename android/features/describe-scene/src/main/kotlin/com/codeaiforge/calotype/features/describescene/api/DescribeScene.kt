// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.describescene.api

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.util.Log
import com.codeaiforge.calotype.shared.camera.CameraController
import com.codeaiforge.calotype.shared.camera.Facing
import com.codeaiforge.calotype.shared.ml.FrameModels
import com.codeaiforge.calotype.shared.ml.RgbImage
import com.codeaiforge.calotype.shared.nativebridge.CalotypeCore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.calotype_ffi.decodeJpeg

private const val TAG = "CalotypeAssist"

/** Every view and photo is measured at this size: focus thresholds depend on it. */
private const val VIEW_SIDE = 512

/** Pause between live samples: about two a second with the models' own time. */
private const val SAMPLE_MS = 150L

/**
 * Assist's eyes (Figma screens 5 and 15): the live view sampled from the newest RAW frame, and
 * saved photos, measured with the on-device models only. Works offline; nothing is stored.
 */
class DescribeScene(context: Context, private val camera: CameraController) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var sampling: Job? = null
    private val mutableScene = MutableStateFlow<Scene?>(null)

    /** The latest live view, about twice a second while [start]ed; null before the first. */
    val scene: StateFlow<Scene?> = mutableScene.asStateFlow()

    fun start() {
        if (sampling?.isActive == true) return
        sampling =
            scope.launch {
                while (isActive) {
                    view()?.let { mutableScene.value = measured(it, expressions = false) }
                    delay(SAMPLE_MS)
                }
            }
    }

    fun stop() {
        sampling?.cancel()
    }

    /** "Describe scene": the live view now, with expressions. Null if no frame is ready. */
    suspend fun describeView(): Description? = withContext(Dispatchers.Default) {
        view()?.let { describe(measured(it, expressions = true)) }
    }

    /** The newest frame as a small upright image, or null if the ring is empty or copying fails. */
    private fun view(): RgbImage? {
        val taken = camera.takeNewest() ?: return null
        return try {
            CalotypeCore.ingest(taken, "${Build.MANUFACTURER} ${Build.MODEL}").use {
                val p = it.preview(VIEW_SIDE.toUInt(), camera.sensorOrientation.toUShort())
                RgbImage(p.width.toInt(), p.height.toInt(), p.rgb)
            }
        } catch (
            // A frame that fails to copy is skipped; the next comes shortly.
            @Suppress("TooGenericExceptionCaught") e: Exception
        ) {
            Log.w(TAG, "frame skipped", e)
            null
        } finally {
            taken.close()
        }
    }

    private fun measured(image: RgbImage, expressions: Boolean): Scene =
        measured(appContext, image, expressions, front = camera.facing.value == Facing.Front)

    companion object {
        /** A saved photo's description (screen 15). */
        suspend fun describePhoto(context: Context, jpeg: ByteArray): Description = withContext(Dispatchers.Default) {
            val small = decodeJpeg(jpeg, VIEW_SIDE.toUInt())
            describe(
                measured(
                    context.applicationContext,
                    RgbImage(small.width.toInt(), small.height.toInt(), small.rgb),
                    expressions = true,
                    front = false
                )
            )
        }

        private fun measured(context: Context, image: RgbImage, expressions: Boolean, front: Boolean): Scene {
            val start = SystemClock.elapsedRealtime()
            val faces = FrameModels.analyse(context, image).faces
            val found = if (expressions && faces.isNotEmpty()) FrameModels.expressions(context, image, faces) else emptyList()
            return measure(image, faces, found, front).also {
                Log.i(
                    TAG,
                    "scene in ${SystemClock.elapsedRealtime() - start} ms: ${faces.size} faces, expressions $found, " +
                        "brightness %.2f, sharpness %s".format(it.brightness, it.sharpness?.let { s -> "%.3f".format(s) })
                )
            }
        }
    }
}
