// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.camera

import android.graphics.ImageFormat
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.InputConfiguration
import android.hardware.camera2.params.OutputConfiguration
import android.media.Image
import android.media.ImageReader
import android.media.ImageWriter
import android.os.Handler
import android.util.Log
import android.util.Size
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

private const val TAG = "CalotypeCamera"

/** How long [CameraController.encodeJpeg] waits for the camera's JPEG by default. */
const val REPROCESS_TIMEOUT_MS = 3_000L

/** Images in flight each way: one being encoded, one left over from a timed-out request. */
private const val REPROCESS_IMAGES = 2

/** The camera's JPEG encoder's answer (#112, ADR-0041). */
sealed interface CameraJpeg {
    /** A JPEG of exactly the given pixels, as the camera wrote it (its own EXIF included). */
    class Encoded(val jpeg: ByteArray, val encoder: String) : CameraJpeg

    /** Not encoded; the caller encodes in software and records [reason]. */
    data class Declined(val reason: String) : CameraJpeg
}

/** A width × height in pixels (android.util.Size is not usable in JVM tests). */
internal data class PixelSize(val width: Int, val height: Int) {
    override fun toString() = "${width}x$height"
}

/** Where reprocessing stands for the open camera. */
internal sealed interface Reprocess {
    data object Off : Reprocess

    data class Unavailable(val reason: String) : Reprocess

    /** Configured at [size]; [haveResult] once the session reported a capture result to reprocess against. */
    data class Ready(val size: PixelSize, val haveResult: Boolean) : Reprocess
}

/**
 * The one size the camera reprocesses at: the RAW stream's (a 4:3 photo without zoom has exactly
 * its pixels, in sensor orientation), when it is a YUV input size and a JPEG output size, and YUV
 * reprocesses to JPEG. Any other size would be scaled by the camera, so it is not used.
 */
internal fun reprocessSize(raw: PixelSize?, yuvInputs: List<PixelSize>, jpegOutputs: List<PixelSize>, yuvToJpeg: Boolean): PixelSize? =
    raw?.takeIf { yuvToJpeg && it in yuvInputs && it in jpegOutputs }

/** Why a [width] × [height] photo is not encoded by the camera in [state], or null if it can be. */
internal fun declineReason(state: Reprocess, width: Int, height: Int): String? = when (state) {
    Reprocess.Off -> "camera JPEG off"
    is Reprocess.Unavailable -> state.reason
    is Reprocess.Ready ->
        when {
            state.size != PixelSize(width, height) -> "photo ${width}x$height, camera reprocesses ${state.size} only"
            !state.haveResult -> "no capture result to reprocess against yet"
            else -> null
        }
}

/**
 * Why this camera cannot hand its JPEG encoder our pixels unchanged, or null if it can: YUV
 * reprocessing must be offered, and noise reduction and edge enhancement must turn off (the
 * reprocess request asks for both off; other ISP controls do not apply to YUV reprocessing).
 */
internal fun unsupportedReason(yuvReprocessing: Boolean, noiseReductionModes: IntArray?, edgeModes: IntArray?): String? = when {
    !yuvReprocessing -> "no YUV reprocessing on this camera"
    noiseReductionModes?.contains(CameraMetadata.NOISE_REDUCTION_MODE_OFF) != true -> "noise reduction cannot be turned off"
    edgeModes?.contains(CameraMetadata.EDGE_MODE_OFF) != true -> "edge enhancement cannot be turned off"
    else -> null
}

/** The reprocessable session's extra input and JPEG output. */
internal class ReprocessSetup(val input: InputConfiguration, val output: OutputConfiguration, val reader: ImageReader, val size: PixelSize)

/**
 * The camera's JPEG encoder through YUV reprocessing (#112, ADR-0041): our pixels go in through an
 * [ImageWriter] on the session's input surface, a reprocess request (noise reduction and edge
 * enhancement off, our quality) sends them to the JPEG output. The session state changes on the
 * camera thread; [encode] runs on the caller's thread and waits for the JPEG.
 */
internal class JpegReprocessor(private val handler: Handler) {
    /** Session pieces [encode] uses; replaced together on the camera thread. */
    private class Live(
        val session: CameraCaptureSession,
        val device: CameraDevice,
        val writer: ImageWriter,
        val reader: ImageReader,
        val size: PixelSize,
        val encoder: String
    )

    @Volatile var wanted = false

    @Volatile private var state: Reprocess = Reprocess.Off

    @Volatile private var live: Live? = null

    @Volatile private var lastResult: TotalCaptureResult? = null

    private var pending: ReprocessSetup? = null

    private val answers = ReprocessAnswers()

    /**
     * Held from dequeueing an input image to submitting its request, and while the writer and
     * reader close: an image is never filled after its writer is gone. Never held while waiting.
     */
    private val gate = ReentrantLock()

    /** Input images queued to the camera and not yet released by it: at [REPROCESS_IMAGES] a dequeue would block. */
    private val inFlight = AtomicInteger(0)

    /** The capture result the last request was made from: each request needs a newer one, so answers stay apart. */
    @Volatile private var lastKey: Long? = null

    /** For a new session on [cameraId] with RAW at [raw]: the input and output to add, or null (the state says why). */
    fun prepare(cameraId: String, c: CameraCharacteristics?, raw: PixelSize?): ReprocessSetup? {
        close(null)
        val (size, reason) = if (wanted) sizeFor(c, raw) else null to null
        if (size == null) {
            if (reason == null) state = Reprocess.Off else refused(reason)
            return null
        }
        val reader =
            ImageReader.newInstance(size.width, size.height, ImageFormat.JPEG, REPROCESS_IMAGES).apply {
                setOnImageAvailableListener({ r -> deliver(r) }, handler)
            }
        Log.i(TAG, "jpeg reprocessing: camera $cameraId at $size")
        return ReprocessSetup(
            InputConfiguration(size.width, size.height, ImageFormat.YUV_420_888),
            OutputConfiguration(reader.surface),
            reader,
            size
        ).also { pending = it }
    }

    /** The size this camera reprocesses at, or why it cannot. */
    private fun sizeFor(c: CameraCharacteristics?, raw: PixelSize?): Pair<PixelSize?, String?> {
        if (c == null) return null to "no camera characteristics"
        val caps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
        val unsupported =
            unsupportedReason(
                caps?.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_YUV_REPROCESSING) == true,
                c.get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES),
                c.get(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES)
            )
        val map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val inputs = runCatching { map?.getInputSizes(ImageFormat.YUV_420_888).orEmpty() }.getOrDefault(emptyArray())
        // A size slower than 20 fps is listed only as high-resolution (BURST_CAPTURE cameras, the Redmi's 12 MP).
        val jpegs = map?.getOutputSizes(ImageFormat.JPEG).orEmpty().toList() + map?.getHighResolutionOutputSizes(ImageFormat.JPEG).orEmpty()
        val toJpeg = runCatching { map?.getValidOutputFormatsForInput(ImageFormat.YUV_420_888)?.contains(ImageFormat.JPEG) == true }
            .getOrDefault(false)
        val size = reprocessSize(raw, inputs.map { PixelSize(it.width, it.height) }, jpegs.map { PixelSize(it.width, it.height) }, toJpeg)
        return when {
            unsupported != null -> null to unsupported
            map == null -> null to "no stream configuration map"
            size == null -> null to "RAW $raw is not a YUV → JPEG reprocess size (inputs ${inputs.toList()})"
            else -> size to null
        }
    }

    /** The session with [setup] is configured; camera thread. */
    fun configured(session: CameraCaptureSession, device: CameraDevice, setup: ReprocessSetup) {
        val input = session.inputSurface
        if (input == null) {
            refused("the session has no input surface")
            return
        }
        pending = null
        val writer = ImageWriter.newInstance(input, REPROCESS_IMAGES, ImageFormat.YUV_420_888)
        inFlight.set(0)
        writer.setOnImageReleasedListener({ inFlight.updateAndGet { maxOf(0, it - 1) } }, handler)
        lastResult = null
        live = Live(session, device, writer, setup.reader, setup.size, "camera hardware (YUV reprocessing, camera ${device.id})")
        state = Reprocess.Ready(setup.size, haveResult = false)
    }

    /** The session with reprocessing was refused or could not be checked; the caller retries without. Camera thread. */
    fun refused(reason: String) {
        close(null)
        Log.w(TAG, "jpeg reprocessing off: $reason")
        state = Reprocess.Unavailable(reason)
    }

    /** A capture result of [session]: the newest is what the next reprocess request is made from. */
    fun result(session: CameraCaptureSession, result: TotalCaptureResult) {
        val l = live ?: return
        if (l.session !== session) return
        lastResult = result
        (state as? Reprocess.Ready)?.takeIf { !it.haveResult }?.let { state = it.copy(haveResult = true) }
    }

    /** Releases the writer and reader; [reason] is what [encode] says until the next session (null: keep the state). Camera thread. */
    fun close(reason: String?) {
        gate.withLock {
            live?.writer?.close()
            live?.reader?.close()
            pending?.reader?.close()
            live = null
            pending = null
            lastResult = null
        }
        if (reason != null) state = if (wanted) Reprocess.Unavailable(reason) else Reprocess.Off
    }

    private fun deliver(reader: ImageReader) {
        val image = runCatching { reader.acquireNextImage() }.getOrNull() ?: return
        val key = image.timestamp
        val jpeg =
            image.use {
                val buffer = it.planes[0].buffer
                ByteArray(buffer.remaining()).also(buffer::get)
            }
        // A JPEG of an earlier, timed-out request is dropped here.
        answers.offer(key, CameraJpeg.Encoded(jpeg, live?.encoder ?: "camera hardware (YUV reprocessing)"))
    }

    /** Why a [width] × [height] photo would be declined now, or null: asked before the pixels are converted. */
    fun declines(width: Int, height: Int): String? =
        declineReason(if (live == null && state is Reprocess.Ready) Reprocess.Unavailable("camera closed") else state, width, height)

    /** [yuv] through the camera's JPEG encoder at [quality], waiting up to [timeoutMs]; any failure declines. */
    fun encode(yuv: Yuv420, quality: Int, timeoutMs: Long): CameraJpeg {
        val l = live
        val result = lastResult
        val key = result?.get(CaptureResult.SENSOR_TIMESTAMP)
        val declined = declines(yuv.width, yuv.height) ?: submitRefusal(l != null && result != null, key, lastKey, inFlight.get())
        if (declined != null || l == null || result == null) return CameraJpeg.Declined(declined ?: "camera closed")
        return try {
            // Not null: submitRefusal declined a result without a timestamp.
            val k = checkNotNull(key)
            answers.expect(k)
            lastKey = k
            submit(l, result, k, yuv, quality)
            answers.await(timeoutMs) ?: CameraJpeg.Declined("no JPEG from the camera within $timeoutMs ms")
        } catch (e: CameraAccessException) {
            CameraJpeg.Declined("reprocessing failed: camera error ${e.reason}")
        } catch (e: IllegalStateException) {
            CameraJpeg.Declined("reprocessing failed: ${e.message}")
        } catch (e: IllegalArgumentException) {
            CameraJpeg.Declined("reprocessing failed: ${e.message}")
        } catch (e: UnsupportedOperationException) {
            CameraJpeg.Declined("reprocessing failed: ${e.message}")
        } finally {
            answers.expect(null)
        }
    }

    /** Fills an input image and submits its request under [gate]; throws IllegalStateException once [l] is closed. */
    private fun submit(l: Live, result: TotalCaptureResult, key: Long, yuv: Yuv420, quality: Int) = gate.withLock {
        check(live === l) { "camera closed" }
        val image = l.writer.dequeueInputImage()
        try {
            fill(image, yuv, key)
        } catch (
            @Suppress("TooGenericExceptionCaught") e: RuntimeException
        ) {
            image.close()
            throw IllegalStateException("could not fill the input image: ${e.message}", e)
        }
        val request =
            l.device.createReprocessCaptureRequest(result).apply {
                addTarget(l.reader.surface)
                // The camera's YUV-domain processing off: the JPEG must hold our pixels as they are.
                set(CaptureRequest.NOISE_REDUCTION_MODE, CameraMetadata.NOISE_REDUCTION_MODE_OFF)
                set(CaptureRequest.EDGE_MODE, CameraMetadata.EDGE_MODE_OFF)
                set(CaptureRequest.JPEG_QUALITY, quality.toByte())
                // Our pixels stay in sensor orientation; the core writes the orientation tag.
                set(CaptureRequest.JPEG_ORIENTATION, 0)
                set(CaptureRequest.JPEG_THUMBNAIL_SIZE, Size(0, 0))
                setTag(key)
            }.build()
        l.writer.queueInputImage(image)
        inFlight.incrementAndGet()
        l.session.capture(
            request,
            object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureFailed(session: CameraCaptureSession, request: CaptureRequest, failure: CaptureFailure) {
                    // A late failure of an earlier request is dropped: its tag is not the awaited key.
                    val tag = request.tag as? Long ?: return
                    answers.offer(tag, CameraJpeg.Declined("reprocess capture failed (reason ${failure.reason})"))
                }
            },
            handler
        )
    }
}

/**
 * Why no request can be submitted now, or null: the session must be open with a capture result,
 * that result newer than the last request's (so their answers have different keys), and an input
 * image free (a dequeue would otherwise block until the camera releases one).
 */
internal fun submitRefusal(open: Boolean, key: Long?, lastKey: Long?, inFlight: Int): String? = when {
    !open -> "camera closed"
    key == null -> "the capture result has no timestamp"
    key == lastKey -> "no new capture result since the last request"
    inFlight >= REPROCESS_IMAGES -> "the camera still holds earlier input images"
    else -> null
}

/** Our pixels into a dequeued input image, stamped with the capture result's sensor timestamp. */
private fun fill(image: Image, yuv: Yuv420, timestampNs: Long) {
    val p = image.planes
    writeYuv420(
        yuv,
        PlaneTarget(p[0].buffer, p[0].rowStride, p[0].pixelStride),
        PlaneTarget(p[1].buffer, p[1].rowStride, p[1].pixelStride),
        PlaneTarget(p[2].buffer, p[2].rowStride, p[2].pixelStride)
    )
    image.timestamp = timestampNs
}

/**
 * The answer to the one reprocess request being waited for, keyed by the sensor timestamp of the
 * capture result it was made from (the reprocessed JPEG carries it; a failure carries it as the
 * request's tag). Answers with another key, or after the first, are dropped.
 */
internal class ReprocessAnswers {
    private val lock = ReentrantLock()
    private val arrived = lock.newCondition()
    private var expected: Long? = null
    private var answer: CameraJpeg? = null

    /** Waits for [key]'s answer from now on; null: waits for none. */
    fun expect(key: Long?) = lock.withLock {
        expected = key
        answer = null
    }

    /** Takes [value] if it answers the awaited request; false (dropped) otherwise. */
    fun offer(key: Long, value: CameraJpeg): Boolean = lock.withLock {
        val wanted = key == expected && answer == null
        if (wanted) {
            answer = value
            arrived.signalAll()
        }
        wanted
    }

    /** The awaited answer, or null after [timeoutMs]. */
    fun await(timeoutMs: Long): CameraJpeg? = lock.withLock {
        var left = TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        while (answer == null && left > 0) left = arrived.awaitNanos(left)
        answer
    }
}
