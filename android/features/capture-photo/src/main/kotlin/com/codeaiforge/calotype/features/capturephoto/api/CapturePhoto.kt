// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.capturephoto.api

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.codeaiforge.calotype.features.capturephoto.data.frameMeta
import com.codeaiforge.calotype.shared.camera.CameraController
import com.codeaiforge.calotype.shared.camera.TakenFrames
import com.codeaiforge.calotype.shared.nativebridge.CalotypeCore
import com.codeaiforge.calotype.shared.storage.saveAppText
import com.codeaiforge.calotype.shared.storage.saveJpegToGallery
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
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

private const val TAG = "CalotypeCapture"
private const val NS_PER_MS = 1e6
private const val HEAP_SAMPLE_MS = 20L
private const val BYTES_PER_MB = 1L shl 20

/** "normalize 562 ms, align 2159 ms (backend), …" from a ProcessingRecord. */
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

    data class Saved(val uri: Uri, val framesMerged: Int, val developMs: Long) : CaptureStatus

    data class Failed(val reason: String) : CaptureStatus
}

/**
 * Shutter → photo (overview §5.3). [capture] returns as soon as the RAW frames are taken from the
 * ring ("ready for the next shot"); copying, developing and saving run in the background, one
 * capture at a time, and survive leaving the screen.
 */
class CapturePhoto internal constructor(private val context: Context, private val camera: CameraController) {
    private val mutableStatus = MutableStateFlow<CaptureStatus>(CaptureStatus.Idle)
    val status: StateFlow<CaptureStatus> = mutableStatus.asStateFlow()

    /** Takes the frames; false if the ring was empty. Cheap enough for the 150 ms budget. */
    fun capture(): Boolean {
        val start = SystemClock.elapsedRealtimeNanos()
        val taken = camera.takeFrames()
        if (taken.count == 0) {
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
            val (result, peakHeap) = withPeakNativeHeap { copied.use { it.develop(camera.sensorOrientation.toUShort()) } }
            val t2 = SystemClock.elapsedRealtime()
            val name = "CALOTYPE_" + SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
            val uri = saveJpegToGallery(context, "$name.jpg", result.jpeg)
            saveAppText(context, "records", "$name.json", result.recordJson)
            val record = JSONObject(result.recordJson)
            val merged = record.getInt("frames_merged")
            Log.i(TAG, "capture: steps " + stepSummary(record))
            Log.i(TAG, "capture: ${CalotypeCore.capabilities()}")
            Log.i(
                TAG,
                "capture: copied in ${t1 - t0} ms, developed ${result.width}x${result.height} from $merged frames " +
                    "in ${t2 - t1} ms, saved in ${SystemClock.elapsedRealtime() - t2} ms; peak native heap ${peakHeap / BYTES_PER_MB} MB"
            )
            mutableStatus.value = CaptureStatus.Saved(uri, merged, t2 - t1)
        } catch (
            // Any failure (camera, core, storage) must resume RAW and tell the user.
            @Suppress("TooGenericExceptionCaught") e: Exception
        ) {
            Log.w(TAG, "capture failed", e)
            camera.resumeRaw()
            mutableStatus.value = CaptureStatus.Failed("Could not save the photo: ${e.message}")
        }
    }

    private fun ingest(taken: TakenFrames): CopiedFrames {
        val metadata = taken.timestampsNs.mapIndexed { i, ts ->
            frameMeta(taken.width, taken.height, ts, taken.results[i], taken.characteristics)
        }
        val buffers = taken.hardwareBuffers()
        try {
            return CalotypeCore.ingest(buffers, metadata, "${Build.MANUFACTURER} ${Build.MODEL}")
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
    }
}

@Composable
fun rememberCapturePhoto(camera: CameraController): CapturePhoto {
    val context = LocalContext.current.applicationContext
    return remember(camera) { CapturePhoto(context, camera) }
}
