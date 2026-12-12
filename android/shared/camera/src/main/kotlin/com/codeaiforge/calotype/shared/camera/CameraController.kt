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
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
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
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val TAG = "CalotypeCamera"

/** About 4 s of capture results at 30 fps (see recentResults). */
private const val RESULTS_KEPT = 120

/** Milliseconds since this process started: the cold-start budget's clock. */
internal fun sinceStart() = android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime()

internal fun mark(step: String) = Log.i(TAG, "startup: $step at +${sinceStart()} ms")

/** Used when the camera reports no SurfaceTexture sizes. */
private val FALLBACK_PREVIEW = Size(1440, 1080)

/** Longest preview edge: enough for a 1080p-wide screen, cheap for overlay shaders. */
private const val MAX_PREVIEW_LONG_EDGE = 1920

/** Which way the camera looks. */
enum class Facing { Back, Front }

/**
 * A camera the user can pick: its id, 35 mm-equivalent focal length and zoom relative to the main
 * back camera (0.6 for an ultra-wide).
 */
data class CameraChoice(val id: String, val equivalentMm: Int, val zoom: Float)

/** Diagonal of a 35 mm frame, for equivalent focal lengths. */
private const val FULL_FRAME_DIAGONAL_MM = 43.27f

/** Camera ids 0..9 are probed for hidden cameras. */
private const val PROBED_IDS = 10

/** Back cameras at most this zoom of the main one count as ultra-wides. */
private const val ULTRA_WIDE_MAX_ZOOM = 0.9f

/**
 * Camera2 session on the main back camera, or the front one after [switchFacing]: a live preview plus a RAW stream kept in a
 * [FrameRing] for zero-shutter-lag capture (docs/architecture/overview.md §5.2).
 *
 * Every Camera2 callback runs on one camera thread. Call [start] as early as possible,
 * [attachPreview] once the preview surface exists, and [close] when the screen stops.
 */
// The one owner of the camera device: open, session, repeating request, ring and frame handover.
@Suppress("TooManyFunctions")
class CameraController private constructor(context: Context, ringCapacity: Int = 12) {
    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(Context.CAMERA_SERVICE) as CameraManager

    // Declared before cameraId, which uses it while the controller is built.
    /**
     * Every camera id, including physical cameras that are only listed inside a logical one (the
     * Redmi's ultra-wide, id 2, is hidden from `cameraIdList` but opens directly; docs/device-notes).
     */
    private val allIds: List<String> by lazy {
        val listed = manager.cameraIdList.toList()
        val physical = listed.flatMap { manager.getCameraCharacteristics(it).physicalCameraIds }
        // Some phones also hide cameras from both lists; small ids that answer are real cameras.
        val probed = (0 until PROBED_IDS).map(Int::toString).filter { id -> runCatching { manager.getCameraCharacteristics(id) }.isSuccess }
        (listed + physical + probed).distinct().also { Log.i(TAG, "cameras: listed $listed, physical $physical, probed $probed") }
    }

    private val thread = HandlerThread("calotype-camera").apply { start() }
    private val handler = Handler(thread.looper)
    private val executor = Executor { handler.post(it) }

    private val mutableState = MutableStateFlow<CameraState>(CameraState.Closed)
    val state: StateFlow<CameraState> = mutableState.asStateFlow()

    /** Newest RAW frames, ready for a capture. Images are closed when evicted. */
    val frames = FrameRing<Image>(ringCapacity)

    private val mutableFacing = MutableStateFlow(Facing.Back)
    val facing: StateFlow<Facing> = mutableFacing.asStateFlow()

    /** Set on the main thread by [switchFacing]; read by the camera thread when it opens. */
    @Volatile private var cameraId: String? = pickCamera(Facing.Back)

    @Volatile private var characteristics = cameraId?.let(manager::getCameraCharacteristics)

    /** Both sides have a RAW camera, so switching is offered (otherwise the button is hidden). */
    val canSwitch: Boolean by lazy { Facing.entries.all { rawCameras(it).isNotEmpty() } }

    private val mutableSelected = MutableStateFlow(cameraId)

    /** The camera in use (changes with [switchFacing] and [select]). */
    val selected: StateFlow<String?> = mutableSelected.asStateFlow()

    /**
     * The back cameras on offer: the main one and any RAW ultra-wide, widest first. Logical
     * multi-cameras and cameras close to the main one's field of view (macro) are left out.
     */
    val backChoices: List<CameraChoice> by lazy {
        val main = pickCamera(Facing.Back) ?: return@lazy emptyList()
        val mainMm = equivalentMm(main) ?: return@lazy emptyList()
        val wide =
            rawCameras(Facing.Back)
                .filter { it != main && !isLogical(it) }
                .mapNotNull { id -> equivalentMm(id)?.let { CameraChoice(id, it.roundToInt(), it / mainMm) } }
                .filter { it.zoom <= ULTRA_WIDE_MAX_ZOOM }
        (wide + CameraChoice(main, mainMm.roundToInt(), 1f)).sortedBy { it.zoom }.also { Log.i(TAG, "cameras: back choices $it") }
    }

    /** The camera's 35 mm-equivalent focal length, from its lens and sensor size. */
    private fun equivalentMm(id: String): Float? {
        val c = manager.getCameraCharacteristics(id)
        val focal = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()
        val size = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        return if (focal == null || size == null) null else focal * FULL_FRAME_DIAGONAL_MM / kotlin.math.hypot(size.width, size.height)
    }

    private fun isLogical(id: String) = manager
        .getCameraCharacteristics(id)
        .get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
        ?.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA) == true

    /** Switches to another back camera from [backChoices]; like [switchFacing], the caller gives a new surface. */
    fun select(choice: CameraChoice) {
        if (choice.id == cameraId) return
        handler.post { closeOnCameraThread() }
        use(choice.id)
    }

    private fun use(id: String?) {
        cameraId = id
        characteristics = id?.let(manager::getCameraCharacteristics)
        mutableSelected.value = id
    }

    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var rawReader: ImageReader? = null

    /** The newest preview surface; the GL view can replace it while the camera is opening. */
    private var preview: Surface? = null

    /** Preview size to give the SurfaceTexture before [attachPreview], in sensor orientation (landscape). */
    val previewSize: Size get() = choosePreviewSize()

    /** Sensor rotation relative to the device's natural (portrait) orientation, in degrees. */
    val sensorOrientation: Int get() = characteristics?.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0

    private fun cameras(facing: Facing): List<String> {
        val lens = if (facing == Facing.Back) CameraMetadata.LENS_FACING_BACK else CameraMetadata.LENS_FACING_FRONT
        return allIds.filter { manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == lens }
    }

    private fun rawCameras(facing: Facing): List<String> = cameras(facing).filter { id ->
        manager
            .getCameraCharacteristics(id)
            .get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
            ?.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW) == true
    }

    /** The first camera facing that way with RAW, preferring id "0" at the back (docs/device-notes). */
    private fun pickCamera(facing: Facing): String? {
        val raw = rawCameras(facing)
        return raw.firstOrNull { it == "0" } ?: raw.firstOrNull() ?: cameras(facing).firstOrNull()
    }

    /**
     * Closes this camera and selects the other side. The caller then gives a new preview surface
     * sized by [previewSize] (the sizes differ per camera); [attachPreview] opens the new camera.
     */
    fun switchFacing() {
        if (!canSwitch) return
        val next = if (facing.value == Facing.Back) Facing.Front else Facing.Back
        handler.post { closeOnCameraThread() }
        use(pickCamera(next))
        mutableFacing.value = next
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
        val id = cameraId ?: return fail("This phone has no camera Calotype can use on this side.")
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
                            if (camera.id != cameraId) {
                                // Switched while this one was opening: the other side opens next.
                                camera.close()
                                return
                            }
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

    /** The streaming request (preview + RAW), kept to restart RAW after a capture. */
    private var previewRequest: CaptureRequest? = null

    /**
     * Capture results of recent frames by sensor timestamp, for each frame's metadata. Preview-only
     * results (30 fps while RAW is paused) land here too, so it holds about 4 s of them: at 3 × the
     * ring the oldest RAW frames lost their results (exposure 0 in the DNG).
     */
    private val recentResults = object : LinkedHashMap<Long, TotalCaptureResult>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, TotalCaptureResult>?) = size > RESULTS_KEPT
    }

    private val results =
        object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
                result.get(CaptureResult.SENSOR_TIMESTAMP)?.let { synchronized(recentResults) { recentResults[it] = result } }
            }
        }

    private fun acquire(reader: ImageReader) {
        try {
            reader.acquireNextImage()?.let(frames::add)
        } catch (e: IllegalStateException) {
            // Every reader image is held (a capture is copying them): skip this frame.
            Log.d(TAG, "RAW frame dropped: ${e.message}")
        }
    }

    /**
     * Takes every RAW frame in the ring, with its capture result, and pauses the RAW stream so
     * the preview keeps running while the frames are held. Call [resumeRaw] once they are closed.
     */
    fun takeFrames(): TakenFrames {
        val all = frames.takeAll()
        val found = synchronized(recentResults) { all.map { recentResults[it.timestamp] } }
        // A frame without its capture result has no exposure, levels or noise model: merging it
        // would mislead the noise rule and the merge, so it is left out (never all of them).
        val keep = all.indices.filter { found[it] != null }.ifEmpty { all.indices.toList() }
        all.indices.minus(keep.toSet()).forEach { all[it].close() }
        if (keep.size < all.size) Log.w(TAG, "${all.size - keep.size} RAW frames had no capture result; left out")
        val images = keep.map { all[it] }
        val metadata = keep.map { found[it] }
        handler.post {
            val s = session ?: return@post
            val camera = device ?: return@post
            val surface = preview ?: return@post
            try {
                val previewOnly = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply { addTarget(surface) }
                s.setRepeatingRequest(previewOnly.build(), results, handler)
            } catch (e: CameraAccessException) {
                Log.w(TAG, "could not pause RAW: ${e.reason}")
            } catch (e: IllegalStateException) {
                Log.w(TAG, "could not pause RAW: ${e.message}")
            }
        }
        return TakenFrames(images, metadata, characteristics)
    }

    /**
     * The newest RAW frame alone, without pausing the stream (calibration samples the live view
     * this way); null if the ring is empty. Close it when done.
     */
    fun takeNewest(): TakenFrames? {
        val image = frames.takeNewest() ?: return null
        val result = synchronized(recentResults) { recentResults[image.timestamp] }
        return TakenFrames(listOf(image), listOf(result), characteristics)
    }

    /** Restarts the RAW stream after [takeFrames]; the ring refills. */
    fun resumeRaw() {
        handler.post {
            val s = session ?: return@post
            val request = previewRequest ?: return@post
            try {
                s.setRepeatingRequest(request, results, handler)
            } catch (e: CameraAccessException) {
                Log.w(TAG, "could not resume RAW: ${e.reason}")
            } catch (e: IllegalStateException) {
                Log.w(TAG, "could not resume RAW: ${e.message}")
            }
        }
    }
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
                    setOnImageAvailableListener({ r -> acquire(r) }, handler)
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
                    stabilise(this)
                }
            previewRequest = request.build()
            s.setRepeatingRequest(previewRequest!!, results, handler)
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

    /**
     * Optical stabilisation on for every frame that can end up in a burst (#99): the templates
     * leave it off on some phones (the Redmi's), and it takes a few frames to engage, so it is
     * set on the repeating request, not only at the shutter. Video / preview stabilisation stays
     * off: it overrides OIS and does not apply to RAW.
     */
    private fun stabilise(request: CaptureRequest.Builder) {
        val modes = characteristics?.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION) ?: return
        if (CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON in modes) {
            request.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON)
        }
        request.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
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
        previewRequest = null
        synchronized(recentResults) { recentResults.clear() }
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
