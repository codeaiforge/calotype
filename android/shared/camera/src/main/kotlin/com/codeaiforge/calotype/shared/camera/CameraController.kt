// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.camera

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Size
import android.view.Surface
import java.util.concurrent.Executor
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val TAG = "CalotypeCamera"

/** Milliseconds since this process started: the cold-start budget's clock. */
internal fun sinceStart() = android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime()

internal fun mark(step: String) = Log.i(TAG, "startup: $step at +${sinceStart()} ms")

/** Used when the camera reports no SurfaceTexture sizes. */
private val FALLBACK_PREVIEW = Size(1440, 1080)

/** Longest preview edge: enough for a 1080p-wide screen, cheap for overlay shaders. */
private const val MAX_PREVIEW_LONG_EDGE = 1920

/**
 * Camera2 session on the main back camera: a live preview plus a RAW stream kept in a
 * [FrameRing] for zero-shutter-lag capture (docs/architecture/overview.md §5.2).
 *
 * Every Camera2 callback runs on one camera thread. Call [open] once the preview surface
 * exists and [close] when the screen stops; [release] ends the camera thread.
 */
class CameraController(context: Context, ringCapacity: Int = 12) {
    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val thread = HandlerThread("calotype-camera").apply { start() }
    private val handler = Handler(thread.looper)
    private val executor = Executor { handler.post(it) }

    private val mutableState = MutableStateFlow<CameraState>(CameraState.Closed)
    val state: StateFlow<CameraState> = mutableState.asStateFlow()

    /** Newest RAW frames, ready for a capture. Images are closed when evicted. */
    val frames = FrameRing<Image>(ringCapacity)

    private val cameraId: String? = pickCamera()
    private val characteristics = cameraId?.let(manager::getCameraCharacteristics)

    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var rawReader: ImageReader? = null

    /** The newest preview surface; the GL view can replace it while the camera is opening. */
    private var preview: Surface? = null

    /** Preview size to give the SurfaceTexture before [open], in sensor orientation (landscape). */
    val previewSize: Size by lazy { choosePreviewSize() }

    /** Sensor rotation relative to the device's natural (portrait) orientation, in degrees. */
    val sensorOrientation: Int get() = characteristics?.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0

    /** Back camera with RAW capability, preferring id "0" (docs/device-notes). */
    private fun pickCamera(): String? {
        val back =
            manager.cameraIdList.filter {
                manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) ==
                    CameraMetadata.LENS_FACING_BACK
            }
        val raw =
            back.filter { id ->
                manager
                    .getCameraCharacteristics(id)
                    .get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
                    ?.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW) == true
            }
        return raw.firstOrNull { it == "0" } ?: raw.firstOrNull() ?: back.firstOrNull()
    }

    private fun choosePreviewSize(): Size {
        val map = characteristics?.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return FALLBACK_PREVIEW
        val sizes = map.getOutputSizes(SurfaceTexture::class.java).orEmpty()
        // Same 4:3 shape as the sensor, so preview and capture frame the same scene.
        return sizes
            .filter { abs(it.width * 3 - it.height * 4) <= 4 && maxOf(it.width, it.height) <= MAX_PREVIEW_LONG_EDGE }
            .maxByOrNull { it.width * it.height }
            ?: sizes.minByOrNull { abs(it.width - MAX_PREVIEW_LONG_EDGE) }
            ?: FALLBACK_PREVIEW
    }

    private fun rawSize(): Size? = characteristics
        ?.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        ?.getOutputSizes(ImageFormat.RAW_SENSOR)
        ?.maxByOrNull { it.width * it.height }

    @SuppressLint("MissingPermission") // checked just below
    fun open(preview: Surface) {
        val id = cameraId ?: return fail("This phone has no back camera Calotype can use.")
        if (appContext.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            return fail("Camera access is off.")
        }
        handler.post {
            this.preview = preview
            device?.let {
                // Already open: move the session to the new surface.
                restartSession(it)
                return@post
            }
            mutableState.value = CameraState.Opening
            mark("openCamera requested")
            try {
                manager.openCamera(
                    id,
                    object : CameraDevice.StateCallback() {
                        override fun onOpened(camera: CameraDevice) {
                            device = camera
                            mark("camera opened")
                            restartSession(camera)
                        }

                        override fun onDisconnected(camera: CameraDevice) {
                            closeOnCameraThread()
                            mutableState.value = CameraState.Failed("Another app took the camera.")
                        }

                        override fun onError(camera: CameraDevice, error: Int) {
                            closeOnCameraThread()
                            mutableState.value = CameraState.Failed("The camera stopped (error $error).")
                        }
                    },
                    handler
                )
            } catch (e: CameraAccessException) {
                fail("The camera is not available: ${e.reason}.")
            }
        }
    }

    private fun restartSession(camera: CameraDevice) {
        session?.close()
        session = null
        frames.clear()
        rawReader?.close()
        rawReader = null
        preview?.let { startSession(camera, it, withRaw = true) }
    }

    private fun startSession(camera: CameraDevice, preview: Surface, withRaw: Boolean) {
        if (!preview.isValid) {
            // The GL view replaced its texture; open() will bring the new surface.
            Log.i(TAG, "preview surface gone; waiting for the next one")
            return
        }
        val raw = if (withRaw) rawSize() else null
        val reader =
            raw?.let {
                // Ring capacity + 2: one image arriving, one being evicted.
                ImageReader.newInstance(it.width, it.height, ImageFormat.RAW_SENSOR, frames.capacity + 2).apply {
                    setOnImageAvailableListener({ r -> r.acquireNextImage()?.let(frames::add) }, handler)
                }
            }
        rawReader = reader
        val callback =
            object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(s: CameraCaptureSession) {
                    mark("session configured (raw=${raw != null})")
                    session = s
                    // Measured on the Redmi: adding RAW after the first preview frame did not
                    // shorten start-up (docs/performance-budgets.md), so both start together.
                    val request =
                        camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                            addTarget(preview)
                            reader?.let { addTarget(it.surface) }
                        }
                    s.setRepeatingRequest(request.build(), null, handler)
                    mutableState.value = CameraState.Previewing(previewSize, raw)
                }

                override fun onConfigureFailed(s: CameraCaptureSession) {
                    reader?.close()
                    rawReader = null
                    if (withRaw) {
                        // Graceful degradation: preview without the RAW ring.
                        Log.w(TAG, "RAW + preview session refused; continuing with preview only")
                        startSession(camera, preview, withRaw = false)
                    } else {
                        mutableState.value = CameraState.Failed("The camera refused the preview.")
                    }
                }
            }
        try {
            val outputs = listOfNotNull(OutputConfiguration(preview), reader?.let { OutputConfiguration(it.surface) })
            camera.createCaptureSession(SessionConfiguration(SessionConfiguration.SESSION_REGULAR, outputs, executor, callback))
        } catch (e: IllegalArgumentException) {
            // Surface abandoned between the check above and here: wait for the next one.
            Log.i(TAG, "preview surface abandoned during setup: ${e.message}")
            reader?.close()
            rawReader = null
        } catch (e: CameraAccessException) {
            fail("The camera is not available: ${e.reason}.")
        }
    }

    fun close() {
        handler.post { closeOnCameraThread() }
    }

    private fun closeOnCameraThread() {
        session?.close()
        session = null
        device?.close()
        device = null
        preview = null
        frames.clear()
        rawReader?.close()
        rawReader = null
        mutableState.value = CameraState.Closed
    }

    /** Closes the camera and ends the camera thread; the controller cannot be reused. */
    fun release() {
        handler.post {
            closeOnCameraThread()
            thread.quitSafely()
        }
    }

    private fun fail(reason: String) {
        Log.w(TAG, reason)
        mutableState.value = CameraState.Failed(reason)
    }
}
