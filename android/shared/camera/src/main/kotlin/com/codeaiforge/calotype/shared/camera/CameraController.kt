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
 * Every Camera2 callback runs on one camera thread. Call [start] as early as possible,
 * [attachPreview] once the preview surface exists, and [close] when the screen stops.
 */
class CameraController private constructor(context: Context, ringCapacity: Int = 12) {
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

    /** Preview size to give the SurfaceTexture before [attachPreview], in sensor orientation (landscape). */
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

    /**
     * Opens the camera and configures the session without waiting for the preview surface
     * (a deferred output), so camera start-up overlaps the UI's. Safe to call repeatedly.
     */
    @SuppressLint("MissingPermission") // checked just below
    fun start() {
        val id = cameraId ?: return fail("This phone has no back camera Calotype can use.")
        if (appContext.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            return fail("Camera access is off.")
        }
        handler.post {
            if (device != null || opening) return@post
            opening = true
            mutableState.value = CameraState.Opening
            mark("openCamera requested")
            try {
                manager.openCamera(
                    id,
                    object : CameraDevice.StateCallback() {
                        override fun onOpened(camera: CameraDevice) {
                            opening = false
                            device = camera
                            mark("camera opened")
                            configure(camera, withRaw = true)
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
                opening = false
                fail("The camera is not available: ${e.reason}.")
            }
        }
    }

    /**
     * Gives the session its preview surface (from a SurfaceTexture sized [previewSize]). Starts the
     * camera if needed. A new surface (the GL view restarted) replaces the old one.
     */
    fun attachPreview(surface: Surface) {
        start()
        handler.post {
            val old = preview
            preview = surface
            val camera = device ?: return@post // onOpened will configure, then attach
            when {
                old == null || old === surface -> attachIfReady(camera)
                // The previous surface is gone: a finalised output cannot change, so reconfigure.
                else -> configure(camera, withRaw = rawReader != null || pendingConfig == null)
            }
        }
    }

    /** Deferred preview output waiting for its surface, and whether it has been finalised. */
    private var pendingConfig: OutputConfiguration? = null
    private var finalized = false
    private var opening = false

    private fun configure(camera: CameraDevice, withRaw: Boolean) {
        session?.close()
        session = null
        finalized = false
        frames.clear()
        rawReader?.close()
        rawReader = null
        val raw = if (withRaw) rawSize() else null
        val reader =
            raw?.let {
                // Ring capacity + 2: one image arriving, one being evicted.
                ImageReader.newInstance(it.width, it.height, ImageFormat.RAW_SENSOR, frames.capacity + 2).apply {
                    setOnImageAvailableListener({ r -> r.acquireNextImage()?.let(frames::add) }, handler)
                }
            }
        rawReader = reader
        val previewConfig = OutputConfiguration(previewSize, SurfaceTexture::class.java)
        pendingConfig = previewConfig
        val outputs = listOfNotNull(previewConfig, reader?.let { OutputConfiguration(it.surface) })
        val callback =
            object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(s: CameraCaptureSession) {
                    mark("session configured (raw=${raw != null})")
                    session = s
                    attachIfReady(camera)
                }

                override fun onConfigureFailed(s: CameraCaptureSession) {
                    reader?.close()
                    rawReader = null
                    if (withRaw) {
                        // Graceful degradation: preview without the RAW ring.
                        Log.w(TAG, "RAW + preview session refused; continuing with preview only")
                        configure(camera, withRaw = false)
                    } else {
                        mutableState.value = CameraState.Failed("The camera refused the preview.")
                    }
                }
            }
        try {
            camera.createCaptureSession(SessionConfiguration(SessionConfiguration.SESSION_REGULAR, outputs, executor, callback))
        } catch (e: CameraAccessException) {
            fail("The camera is not available: ${e.reason}.")
        }
    }

    /** Once both the session and the surface exist: finalise the deferred output and stream. */
    private fun attachIfReady(camera: CameraDevice) {
        val s = session ?: return
        val surface = preview ?: return
        val config = pendingConfig ?: return
        if (!surface.isValid) {
            Log.i(TAG, "preview surface gone; waiting for the next one")
            return
        }
        try {
            if (!finalized) {
                config.addSurface(surface)
                s.finalizeOutputConfigurations(listOf(config))
                finalized = true
            }
            val request =
                camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                    addTarget(surface)
                    rawReader?.let { addTarget(it.surface) }
                }
            s.setRepeatingRequest(request.build(), null, handler)
            mutableState.value = CameraState.Previewing(previewSize, rawReader?.let { Size(it.width, it.height) })
        } catch (e: IllegalArgumentException) {
            // Surface abandoned between the check and here: the next attachPreview brings a new one.
            Log.i(TAG, "preview surface abandoned while attaching: ${e.message}")
        } catch (e: IllegalStateException) {
            Log.i(TAG, "session closed while attaching: ${e.message}")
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
        opening = false
        preview = null
        pendingConfig = null
        finalized = false
        frames.clear()
        rawReader?.close()
        rawReader = null
        mutableState.value = CameraState.Closed
    }

    private fun fail(reason: String) {
        Log.w(TAG, reason)
        mutableState.value = CameraState.Failed(reason)
    }

    companion object {
        @Volatile private var instance: CameraController? = null

        /**
         * One controller per process, so the activity can start the camera before the UI exists
         * and the viewfinder page finds it already opening. Its camera thread lives with the
         * process; [close] releases the camera itself.
         */
        fun get(context: Context): CameraController =
            instance ?: synchronized(this) { instance ?: CameraController(context).also { instance = it } }
    }
}
