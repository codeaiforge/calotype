// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.capturephoto.api

import android.content.Context
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Build
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.codeaiforge.calotype.entities.photo.api.Photo
import com.codeaiforge.calotype.entities.photo.api.PhotoLibrary
import com.codeaiforge.calotype.entities.processingrecord.api.RecordSummary
import com.codeaiforge.calotype.features.capturephoto.data.frameMeta
import com.codeaiforge.calotype.shared.camera.CameraController
import com.codeaiforge.calotype.shared.camera.TakenFrames
import com.codeaiforge.calotype.shared.ml.OnDeviceModels
import com.codeaiforge.calotype.shared.ml.RgbImage
import com.codeaiforge.calotype.shared.nativebridge.CalotypeCore
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import uniffi.calotype_ffi.CopiedFrames
import uniffi.calotype_ffi.FaceRect
import uniffi.calotype_ffi.MlInputs
import uniffi.calotype_ffi.ModelInfo

private const val TAG = "CalotypeCapture"
private const val NS_PER_MS = 1e6
private const val HEAP_SAMPLE_MS = 20L
private const val BYTES_PER_MB = 1L shl 20

private const val HALF = 0.5f

/** Longer side of the models' preview, in px: above both inputs (256 and 128). */
private const val PREVIEW_SIDE = 512u

/** Longer side of the review screen's single-frame "before" image, in px: enough for the screen. */
private const val BEFORE_MAX_SIDE = 1600u

/** "normalize 562 ms, align 2159 ms (backend), …" from a ProcessingRecord. */
/** The mask-guided steps' parameters (white balance, skin tone, sharpening), for on-device checks. */
private fun decisions(record: JSONObject): String {
    val steps = record.getJSONArray("steps")
    return (0 until steps.length()).map(steps::getJSONObject)
        .filter { it.getString("name") in setOf("white_balance_ccm", "tone_skin", "sharpen") }
        .joinToString("; ") { "${it.getString("name")} ${it.getJSONObject("params")}" }
}

private fun stepSummary(record: JSONObject): String {
    val steps = record.getJSONArray("steps")
    return (0 until steps.length()).joinToString { i ->
        val step = steps.getJSONObject(i)
        val backend = step.getJSONObject("params").optString("backend")
        "%s %.0f ms%s".format(step.getString("name"), step.getDouble("duration_ms"), if (backend.isEmpty()) "" else " ($backend)")
    }
}

sealed interface CaptureStatus {
    data object Idle : CaptureStatus

    data class Working(val step: String) : CaptureStatus

    data class Saved(val photo: Photo, val uri: Uri, val framesMerged: Int, val developMs: Long) : CaptureStatus

    data class Failed(val reason: String) : CaptureStatus
}

/**
 * Shutter → photo (overview §5.3). [capture] returns as soon as the RAW frames are taken from the
 * ring ("ready for the next shot"); copying, developing and saving run in the background, one
 * capture at a time, and survive leaving the screen.
 */
class CapturePhoto internal constructor(context: Context, private val camera: CameraController) {
    private val library = PhotoLibrary(context)
    private val appContext = context.applicationContext
    private val mutableStatus = MutableStateFlow<CaptureStatus>(CaptureStatus.Idle)
    val status: StateFlow<CaptureStatus> = mutableStatus.asStateFlow()

    init {
        // Compiling the models takes seconds the first time: do it while the user frames the shot.
        // A failure here is logged and retried at capture, where analyse() falls back without them.
        worker.launch { runCatching { models(appContext) }.onFailure { Log.w(TAG, "model warm-up failed", it) } }
    }

    /** Takes the frames; false if the ring was empty. Cheap enough for the 150 ms budget. */
    fun capture(): Boolean {
        val start = SystemClock.elapsedRealtimeNanos()
        val taken = camera.takeFrames()
        if (taken.count == 0) {
            Log.w(TAG, "capture: no frames in the ring")
            camera.resumeRaw()
            mutableStatus.value = CaptureStatus.Failed("No frames yet. Hold on a moment.")
            return false
        }
        Log.i(
            TAG,
            "capture: ready after %.1f ms (%d frames)".format((SystemClock.elapsedRealtimeNanos() - start) / NS_PER_MS, taken.count)
        )
        mutableStatus.value = CaptureStatus.Working("Copying frames")
        worker.launch { process(taken) }
        return true
    }

    private fun process(taken: TakenFrames) {
        try {
            val t0 = SystemClock.elapsedRealtime()
            val copied = taken.use(::ingest)
            camera.resumeRaw()
            val t1 = SystemClock.elapsedRealtime()
            mutableStatus.value = CaptureStatus.Working("Developing")
            // The app is portrait-only: the sensor orientation turns the image upright.
            val rotation = camera.sensorOrientation.toUShort()
            copied.use { frames ->
                val ml = analyse(frames, rotation)
                val (result, peakHeap) = withPeakNativeHeap { frames.develop(rotation, ml) }
                val t2 = SystemClock.elapsedRealtime()
                val photo = Photo.takenNow()
                val uri = library.add(photo, result.jpeg, result.recordJson)
                report(result.recordJson, t1 - t0, t2 - t1, SystemClock.elapsedRealtime() - t2, result.width, result.height, peakHeap)
                mutableStatus.value = CaptureStatus.Saved(photo, uri, JSONObject(result.recordJson).getInt("frames_merged"), t2 - t1)
                saveBefore(frames, photo, result.recordJson, rotation)
                if (appContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) saveBurst(frames, photo)
            }
        } catch (
            // Any failure (camera, core, storage) must resume RAW and tell the user.
            @Suppress("TooGenericExceptionCaught") e: Exception
        ) {
            Log.w(TAG, "capture failed", e)
            camera.resumeRaw()
            mutableStatus.value = CaptureStatus.Failed("Could not save the photo: ${e.message}")
        }
    }

    /**
     * Runs the on-device models (models/README.md) on a small upright preview of the burst. Any
     * failure only costs the skin- and face-aware processing: the photo develops without it.
     */
    private fun analyse(frames: CopiedFrames, rotation: UShort): MlInputs? = try {
        val start = SystemClock.elapsedRealtime()
        val preview = frames.preview(PREVIEW_SIDE, rotation)
        val image = RgbImage(preview.width.toInt(), preview.height.toInt(), preview.rgb)
        val found = models(appContext).analyse(image)
        Log.i(
            TAG,
            "capture: models found ${found.faces.size} faces (scores ${found.faces.map { "%.2f".format(it.score) }}) in " +
                "${SystemClock.elapsedRealtime() - start} ms; skin max %.2f, share > 0.5 %.3f".format(
                    found.skin.max(),
                    found.skin.count { it > HALF }.toFloat() / found.skin.size
                )
        )
        MlInputs(
            skinWidth = found.skinWidth.toUInt(),
            skinHeight = found.skinHeight.toUInt(),
            skin = found.skin.toList(),
            faces = found.faces.map { FaceRect(it.x0, it.y0, it.x1, it.y1, it.score) },
            models = OnDeviceModels.cards.map { ModelInfo(it.name, it.version, it.purpose) }
        )
    } catch (
        @Suppress("TooGenericExceptionCaught") e: Exception
    ) {
        Log.w(TAG, "on-device models failed; developing without them", e)
        null
    }

    /**
     * The review screen's "before": the reference frame developed alone, small. Runs after the
     * photo is saved; if it fails, only the comparison is missing.
     */
    private fun saveBefore(frames: CopiedFrames, photo: Photo, recordJson: String, rotation: UShort) {
        try {
            val reference = RecordSummary.parse(recordJson)?.referenceIndex ?: 0
            library.addBefore(photo, frames.developSingle(reference.toUInt(), rotation, BEFORE_MAX_SIDE).jpeg)
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception
        ) {
            Log.w(TAG, "before image failed", e)
        }
    }

    /**
     * Debug builds only: the RAW burst as DNGs in files/bursts/<photo>/, for tuning the pipeline
     * on the desktop (tools/scripts/pull-bursts.sh). App-private, never in the gallery.
     */
    private fun saveBurst(frames: CopiedFrames, photo: Photo) {
        try {
            val dir = File(appContext.getExternalFilesDir("bursts"), photo.name).apply { mkdirs() }
            Log.i(TAG, "capture: saved ${frames.saveDngs(dir.path)} DNGs to bursts/${dir.name}")
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception
        ) {
            Log.w(TAG, "burst save failed", e)
        }
    }

    @Suppress("LongParameterList")
    private fun report(recordJson: String, copyMs: Long, developMs: Long, saveMs: Long, width: UInt, height: UInt, peakHeap: Long) {
        val record = JSONObject(recordJson)
        Log.i(TAG, "capture: steps " + stepSummary(record))
        Log.i(TAG, "capture: decisions " + decisions(record))
        Log.i(TAG, "capture: ${CalotypeCore.capabilities()}")
        Log.i(
            TAG,
            "capture: copied in $copyMs ms, developed ${width}x$height from ${record.getInt("frames_merged")} frames " +
                "in $developMs ms, saved in $saveMs ms; peak native heap ${peakHeap / BYTES_PER_MB} MB"
        )
    }

    private fun ingest(taken: TakenFrames): CopiedFrames {
        val metadata = taken.timestampsNs.mapIndexed { i, ts ->
            frameMeta(taken.width, taken.height, ts, taken.results[i], taken.characteristics)
        }
        val buffers = taken.hardwareBuffers()
        try {
            // The record's device names the camera too: "Xiaomi … · front camera".
            val device = "${Build.MANUFACTURER} ${Build.MODEL} · ${camera.facing.value.name.lowercase()} camera"
            return CalotypeCore.ingest(buffers, metadata, device)
        } finally {
            buffers.forEach { it.close() }
        }
    }

    /** Runs [block], sampling the native heap meanwhile; returns its result and the peak in bytes. */
    private fun <T> withPeakNativeHeap(block: () -> T): Pair<T, Long> {
        var peak = Debug.getNativeHeapAllocatedSize()
        val sampler =
            sampling.launch {
                while (isActive) {
                    peak = maxOf(peak, Debug.getNativeHeapAllocatedSize())
                    delay(HEAP_SAMPLE_MS)
                }
            }
        try {
            return block() to peak
        } finally {
            sampler.cancel()
        }
    }

    private companion object {
        /** One capture at a time, outliving the screen. */
        val worker = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
        val sampling = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        // Compiled once and kept for the process. Touched only on [worker], so no locking.
        private var compiled: OnDeviceModels? = null

        fun models(context: Context): OnDeviceModels = compiled ?: OnDeviceModels(context).also { compiled = it }
    }
}

@Composable
fun rememberCapturePhoto(camera: CameraController): CapturePhoto {
    val context = LocalContext.current.applicationContext
    return remember(camera) { CapturePhoto(context, camera) }
}
