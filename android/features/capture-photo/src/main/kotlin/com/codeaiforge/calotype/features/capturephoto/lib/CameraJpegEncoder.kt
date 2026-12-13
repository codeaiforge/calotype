// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.capturephoto.lib

import android.graphics.BitmapFactory
import android.util.Log
import com.codeaiforge.calotype.features.capturephoto.config.HARDWARE_JPEG
import com.codeaiforge.calotype.features.capturephoto.config.HARDWARE_JPEG_DIR
import com.codeaiforge.calotype.features.capturephoto.config.HARDWARE_JPEG_SWITCH
import com.codeaiforge.calotype.shared.camera.CameraController
import com.codeaiforge.calotype.shared.camera.CameraJpeg
import com.codeaiforge.calotype.shared.camera.Yuv420
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.log10
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import uniffi.calotype_ffi.JpegEncoder
import uniffi.calotype_ffi.JpegOutcome
import uniffi.calotype_ffi.YuvImage

/** Debug builds log each photo's hardware vs software JPEG difference under this tag (#112). */
private const val TAG = "CalotypeHardwareJpeg"

/** JPEG pairs kept for the comparison; older ones are deleted. */
private const val PAIRS_KEPT = 5

private const val PEAK = 255.0
private const val DECIBELS = 10.0
private const val BYTE = 0xFF
private const val RED_SHIFT = 16
private const val GREEN_SHIFT = 8

/** Whether photos go through the camera's encoder: [HARDWARE_JPEG], or in a debug build the [HARDWARE_JPEG_SWITCH] file. */
internal fun hardwareJpegOn(constant: Boolean, debug: Boolean, switchFile: Boolean): Boolean = constant || (debug && switchFile)

/** The camera's encoder for [camera], or null when it is off; a debug build with the switch file also compares. */
internal fun cameraJpegEncoder(camera: CameraController, filesDir: File, debug: Boolean): CameraJpegEncoder? {
    val switch = debug && File(filesDir, HARDWARE_JPEG_SWITCH).exists()
    if (!hardwareJpegOn(HARDWARE_JPEG, debug, switch)) return null
    camera.useJpegReprocessing(true)
    return CameraJpegEncoder(camera, if (switch) File(filesDir, HARDWARE_JPEG_DIR) else null)
}

/**
 * The core's [JpegEncoder] over the camera's JPEG encoder (#112, ADR-0041): YUV in, the camera's
 * JPEG or its reason to decline out. With [compareDir], each photo's two encodes are saved there
 * and their difference logged (docs/tests/hardware-jpeg.md).
 */
internal class CameraJpegEncoder(private val camera: CameraController, private val compareDir: File?) : JpegEncoder {
    override fun declines(width: UInt, height: UInt): String? = camera.jpegDeclines(width.toInt(), height.toInt())

    /** Never throws into the core (a throw would fail the develop): any error declines. */
    override fun encode(image: YuvImage, quality: UByte): JpegOutcome = declineOnError {
        val yuv = Yuv420(image.width.toInt(), image.height.toInt(), image.y, image.u, image.v)
        when (val r = camera.encodeJpeg(yuv, quality.toInt())) {
            is CameraJpeg.Encoded -> JpegOutcome.Encoded(r.jpeg, r.encoder)
            is CameraJpeg.Declined -> JpegOutcome.Declined(r.reason).also { Log.i(TAG, "camera declined: ${r.reason}") }
        }
    }

    override fun compare(): Boolean = compareDir != null

    override fun compared(hardware: ByteArray, software: ByteArray, softwareMs: Double) {
        val dir = compareDir ?: return
        // Off the develop thread: decoding two full-size JPEGs takes a while.
        background.launch {
            runCatching { saveAndMeasure(dir, hardware, software, softwareMs) }
                .onFailure { Log.w(TAG, "comparison failed", it) }
        }
    }

    private fun saveAndMeasure(dir: File, hardware: ByteArray, software: ByteArray, softwareMs: Double) {
        dir.mkdirs()
        val stamp = System.currentTimeMillis()
        File(dir, "$stamp-hardware.jpg").writeBytes(hardware)
        File(dir, "$stamp-software.jpg").writeBytes(software)
        dir.listFiles().orEmpty().sortedByDescending { it.name }.drop(2 * PAIRS_KEPT).forEach { it.delete() }
        val a = BitmapFactory.decodeByteArray(hardware, 0, hardware.size)
        val b = BitmapFactory.decodeByteArray(software, 0, software.size)
        require(a != null && b != null && a.width == b.width && a.height == b.height) { "the two JPEGs do not decode alike" }
        val pa = IntArray(a.width * a.height).also { a.getPixels(it, 0, a.width, 0, 0, a.width, a.height) }
        val pb = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
        a.recycle()
        b.recycle()
        val f = fidelity(pa, pb)
        Log.i(
            TAG,
            "compare $stamp: ${hardware.size} vs ${software.size} bytes, software encode %.0f ms; %s"
                .format(Locale.ROOT, softwareMs, f)
        )
    }

    private companion object {
        val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}

/**
 * [block]'s outcome, or Declined with the error when it throws; an interrupt is declined too and
 * the thread's interrupt flag set again, so the caller still sees it.
 */
internal fun declineOnError(block: () -> JpegOutcome): JpegOutcome = try {
    block()
} catch (e: InterruptedException) {
    Thread.currentThread().interrupt()
    JpegOutcome.Declined("interrupted: ${e.message}")
} catch (
    // Whatever the camera side throws must not reach the core: the photo falls back to software.
    @Suppress("TooGenericExceptionCaught") e: Exception
) {
    JpegOutcome.Declined("camera encoder error: ${e.javaClass.simpleName}: ${e.message}")
}

/** How far two decoded images differ over their RGB channels: PSNR in dB (infinite when equal), the largest error, the mean error. */
internal data class Fidelity(val psnrDb: Double, val maxError: Int, val meanError: Double) {
    override fun toString() = "PSNR %.2f dB, max error %d, mean error %.3f".format(Locale.ROOT, psnrDb, maxError, meanError)
}

/** [Fidelity] of two ARGB pixel arrays of the same image size (alpha ignored). */
internal fun fidelity(a: IntArray, b: IntArray): Fidelity {
    require(a.size == b.size && a.isNotEmpty()) { "${a.size} vs ${b.size} pixels" }
    var squares = 0.0
    var sum = 0L
    var max = 0
    for (i in a.indices) {
        for (shift in intArrayOf(RED_SHIFT, GREEN_SHIFT, 0)) {
            val d = abs((a[i] shr shift and BYTE) - (b[i] shr shift and BYTE))
            squares += d.toDouble() * d
            sum += d
            if (d > max) max = d
        }
    }
    val n = 3.0 * a.size
    val mse = squares / n
    val psnr = if (mse == 0.0) Double.POSITIVE_INFINITY else DECIBELS * log10(PEAK * PEAK / mse)
    return Fidelity(psnr, max, sum / n)
}
