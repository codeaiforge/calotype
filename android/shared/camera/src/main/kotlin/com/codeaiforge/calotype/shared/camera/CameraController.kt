// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.camera

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.ApplicationInfo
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
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Size
import android.view.Surface
import java.io.File
import java.util.concurrent.Executor
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull

private const val TAG = "CalotypeCamera"

private const val NS_PER_MS = 1_000_000L

/** About 4 s of capture results at 30 fps (see recentResults). */
private const val RESULTS_KEPT = 120

/** A burst spans at most this before its newest frame: 12 frames at the slowest preview rate fit. */
private const val MAX_BURST_SPAN_NS = 2_000_000_000L

/** The hand's motion is measured over this window before the shutter (#97). */
private const val MOTION_WINDOW_NS = 500_000_000L

/** How often the settle wait looks at the gyroscope. */
private const val STILL_POLL_MS = 50L

private const val NANOS_PER_MILLI = 1_000_000L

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

private const val HALF_TURN_DEGREES = 180

private const val HALF = 0.5f

/** After a disconnect, time for our own close to show up as "available" before deciding busy or failed. */
private const val DISCONNECT_SETTLE_MS = 500L

/** Back cameras at most this zoom of the main one count as ultra-wides. */
private const val ULTRA_WIDE_MAX_ZOOM = 0.9f

/** The most [CameraController.setCropZoom] crops: a 12 MP frame keeps 0.48 MP (core MAX_CROP_ZOOM). */
const val MAX_CROP_ZOOM = 5f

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
    private val oisOffForTest get() =
        appContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0 && File(appContext.filesDir, "ois-off").exists()

    // Declared before cameraId, which uses it while the controller is built.
    /**
     * Every camera id, including physical cameras that are only listed inside a logical one (the
     * Redmi's ultra-wide, id 2, is hidden from `cameraIdList` but opens directly; docs/device-notes).
     */
    private val allIds: List<String> by lazy { allCameraIds(manager) }

    private val thread = HandlerThread("calotype-camera").apply { start() }
    private val handler = Handler(thread.looper)
    private val executor = Executor { handler.post(it) }

    /** The camera's JPEG encoder through YUV reprocessing, when wanted (#112, ADR-0041). */
    private val reprocessor = JpegReprocessor(handler)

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

    /** Cameras the camera manager reports unavailable (opened by any app, this one included). Camera thread only. */
    private val unavailable = mutableSetOf<String>()

    init {
        // Figma screen 36: the camera another app held is free again, so the page can reopen it.
        manager.registerAvailabilityCallback(
            executor,
            object : CameraManager.AvailabilityCallback() {
                override fun onCameraAvailable(id: String) {
                    unavailable -= id
                    if (id == cameraId) mutableState.update { stateAfter(it, CameraEvent.Available) }
                }

                override fun onCameraUnavailable(id: String) {
                    unavailable += id
                }
            }
        )
    }

    /** Leaves [CameraState.InUse] so the camera can be opened again (Try again on screen 36). */
    fun retry() {
        mutableState.update { stateAfter(it, CameraEvent.Retry) }
    }

    private val mutableCropZoom = MutableStateFlow(1f)

    /**
     * How much the selected camera's frame is cropped, 1 to [MAX_CROP_ZOOM]: the preview shows
     * and the photo keeps the centre 1/zoom of the frame, at its own pixel count (the core crops
     * after develop; nothing is upscaled). The RAW stream and 3A are untouched. Back to 1 whenever
     * the camera changes.
     */
    val cropZoom: StateFlow<Float> = mutableCropZoom.asStateFlow()

    fun setCropZoom(zoom: Float) {
        mutableCropZoom.value = zoom.coerceIn(1f, MAX_CROP_ZOOM)
    }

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
    private fun equivalentMm(id: String): Float? = equivalentMm(manager.getCameraCharacteristics(id))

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
        mutableCropZoom.value = 1f
        mutableSelected.value = id
        // A tapped point, lock and EV belong to the camera they were set on.
        handler.post {
            region = null
            faceMeter.reset()
        }
        mutableMetering.value = meteringDefaults()
    }

    private val mutableMetering by lazy { MutableStateFlow(meteringDefaults()) }

    /** Tap-to-focus, AE/AF lock and exposure compensation of the camera in use. */
    val metering: StateFlow<MeteringState> by lazy { mutableMetering.asStateFlow() }

    /** The tapped AF / AE region in active-array pixels; camera thread only. */
    private var region: Region? = null

    /** The newest crop region the camera reported (changes with zoom); camera thread only. */
    private var lastCrop: Region? = null

    /** The detected face metered on while nobody tapped (#126); camera thread only. */
    private val faceMeter = FaceMeter()

    /** The front camera meters on the face it detects itself (Camera2 SIMPLE face detection). */
    private val facesMetered: Boolean get() = characteristics?.let { c ->
        c.get(CameraCharacteristics.LENS_FACING) == CameraMetadata.LENS_FACING_FRONT &&
            (c.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE) ?: 0) > 0 &&
            c.get(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES)
                ?.contains(CameraMetadata.STATISTICS_FACE_DETECT_MODE_SIMPLE) == true
    } == true

    /** The RAW stream is paused while a capture holds the ring's frames; camera thread only. */
    private var rawPaused = false

    private fun meteringDefaults(): MeteringState {
        val c = characteristics ?: return MeteringState()
        val range = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
        val step = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)?.toFloat() ?: 0f
        // A fixed-focus lens (the Redmi's ultra-wide and front camera) only meters where tapped.
        val canFocus =
            (c.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f) > 0f &&
                (c.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF) ?: 0) > 0 &&
                c.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)?.contains(CameraMetadata.CONTROL_AF_MODE_AUTO) == true
        return MeteringState(evStep = step, evMin = range?.lower ?: 0, evMax = range?.upper ?: 0, canFocus = canFocus)
    }

    /**
     * Focuses and meters at [point] on the preview (shares of a view [viewAspect] = width / height
     * wide, filled by the centre-cropped camera image); [lock] also holds AE until the next tap.
     * The point goes through the preview's crop, mirror and rotation to the active array.
     */
    fun focusAt(point: PreviewPoint, viewAspect: Float, lock: Boolean = false) {
        val c = characteristics ?: return
        val preview = previewSize
        val upright = if (sensorOrientation % HALF_TURN_DEGREES !=
            0
        ) {
            preview.height.toFloat() / preview.width
        } else {
            preview.width.toFloat() / preview.height
        }
        // The viewfinder's zoom is a GL centre crop (#71): undo it so the tap lands on the full frame.
        val z = cropZoom.value.coerceAtLeast(1f)
        val unzoomed = PreviewPoint(HALF + (point.x - HALF) / z, HALF + (point.y - HALF) / z)
        val sensor = viewToSensor(unzoomed, viewAspect, upright, sensorOrientation, mirrored = facing.value == Facing.Front)
        val active = c.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return
        mutableMetering.value = mutableMetering.value.copy(point = point, locked = lock)
        handler.post {
            val crop = lastCrop ?: Region(0, 0, active.width(), active.height())
            region = meteringRegion(sensor, crop, preview.width.toFloat() / preview.height)
            stream()
            if (mutableMetering.value.canFocus) triggerFocus()
        }
    }

    /** Holds (or releases) AE/AF at the current point; with no point, at the centre. */
    fun setLocked(locked: Boolean, viewAspect: Float) {
        if (locked && mutableMetering.value.point == null) return focusAt(PreviewPoint.Centre, viewAspect, lock = true)
        mutableMetering.value = mutableMetering.value.copy(locked = locked)
        handler.post { stream() }
    }

    /** Sets exposure compensation in the camera's steps, kept within its range. */
    fun setExposureSteps(steps: Int) {
        val m = mutableMetering.value
        val clamped = steps.coerceIn(m.evMin, m.evMax)
        if (clamped == m.evSteps) return
        mutableMetering.value = m.copy(evSteps = clamped)
        handler.post { stream() }
    }

    /** Re-issues the repeating request with the current metering; camera thread. */
    private fun stream() {
        val s = session ?: return
        val camera = device ?: return
        val surface = preview ?: return
        try {
            previewRequest = streamingRequest(camera, surface, withRaw = true)
            s.setRepeatingRequest(if (rawPaused) streamingRequest(camera, surface, withRaw = false) else previewRequest!!, results, handler)
        } catch (e: CameraAccessException) {
            Log.w(TAG, "could not update metering: ${e.reason}")
        } catch (e: IllegalStateException) {
            Log.w(TAG, "could not update metering: ${e.message}")
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "could not update metering: ${e.message}")
        }
    }

    /** Restarts the AF scan in the tapped region (cancel, then start); camera thread. */
    private fun triggerFocus() {
        val s = session ?: return
        val camera = device ?: return
        val surface = preview ?: return
        try {
            for (trigger in listOf(CameraMetadata.CONTROL_AF_TRIGGER_CANCEL, CameraMetadata.CONTROL_AF_TRIGGER_START)) {
                val request =
                    camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                        addTarget(surface)
                        stabilise(this)
                        meter(this)
                        set(CaptureRequest.CONTROL_AF_TRIGGER, trigger)
                    }
                s.capture(request.build(), results, handler)
            }
        } catch (e: CameraAccessException) {
            Log.w(TAG, "could not focus: ${e.reason}")
        } catch (e: IllegalStateException) {
            Log.w(TAG, "could not focus: ${e.message}")
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "could not focus: ${e.message}")
        }
    }

    /**
     * Applies exposure compensation, AE lock and the tapped region (AE always, AF on a lens that
     * focuses, in AUTO mode so it stays where the tap put it). Without a tap, a detected face is
     * metered [FaceMeter.BIAS_EV] below grey (AE only, tagged [FaceMetering] for the record);
     * otherwise the template's continuous AF and whole-frame metering stay.
     */
    private fun meter(request: CaptureRequest.Builder) {
        val m = mutableMetering.value
        if (facesMetered) request.set(CaptureRequest.STATISTICS_FACE_DETECT_MODE, CameraMetadata.STATISTICS_FACE_DETECT_MODE_SIMPLE)
        val face = if (region == null) faceMeter.region else null
        val steps = if (face != null) (m.evSteps + m.stepsFor(FaceMeter.BIAS_EV)).coerceIn(m.evMin, m.evMax) else m.evSteps
        request.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, steps)
        request.set(CaptureRequest.CONTROL_AE_LOCK, m.locked)
        if (face != null) request.setTag(FaceMetering((steps - m.evSteps) * m.evStep))
        val r = region ?: face ?: return
        val area =
            arrayOf(MeteringRectangle(android.graphics.Rect(r.left, r.top, r.right, r.bottom), MeteringRectangle.METERING_WEIGHT_MAX))
        if ((characteristics?.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE) ?: 0) >
            0
        ) {
            request.set(CaptureRequest.CONTROL_AE_REGIONS, area)
        }
        if (m.canFocus && face == null) {
            request.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_AUTO)
            request.set(CaptureRequest.CONTROL_AF_REGIONS, area)
        }
    }

    /** The streaming request: preview, RAW unless [withRaw] is false, OIS and metering. */
    private fun streamingRequest(camera: CameraDevice, surface: Surface, withRaw: Boolean): CaptureRequest = camera
        .createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
        .apply {
            addTarget(surface)
            if (withRaw) rawReader?.let { addTarget(it.surface) }
            stabilise(this)
            meter(this)
        }.build()

    private var device: CameraDevice? = null

    /** Read by a manual sequence on another thread to see whether the session changed. */
    @Volatile private var session: CameraCaptureSession? = null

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
        // An InUse left from earlier (another page, the app in the background) is stale: this open decides afresh.
        retry()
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
                            // Busy only if someone else now holds it (screen 36); otherwise a failure. The
                            // manager counts this app's own open as "unavailable" too, and its "available"
                            // for our close comes shortly after: decide once that has had time to arrive.
                            val id = camera.id
                            handler.postDelayed({
                                if (device == null) setState(stateAfterDisconnect(id in unavailable))
                            }, DISCONNECT_SETTLE_MS)
                        }

                        override fun onError(camera: CameraDevice, error: Int) {
                            closeOnCameraThread()
                            setState(stateAfterError(error))
                        }
                    },
                    handler
                )
            } catch (e: CameraAccessException) {
                opening = false
                setState(stateAfterAccessException(e.reason))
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
                reprocessor.result(session, result)
                result.get(CaptureResult.SCALER_CROP_REGION)?.let { lastCrop = Region(it.left, it.top, it.right, it.bottom) }
                // Never while a capture holds the ring: the burst's exposure must not move.
                if (facesMetered && region == null && !rawPaused) {
                    val faces = result.get(CaptureResult.STATISTICS_FACES).orEmpty().map {
                        Region(it.bounds.left, it.bounds.top, it.bounds.right, it.bounds.bottom)
                    }
                    if (faceMeter.update(faces)) stream()
                }
            }
        }

    /** Sensor timestamp of the newest RAW frame that reached the ring. */
    private val rawArrived = MutableStateFlow(0L)

    /** Frames that started at or before this belong to an aborted manual sequence (camera thread). */
    private var staleUntilNs = 0L

    /** While > 0, frames that started after this follow a manual sequence's last frame (camera thread). */
    private var staleAfterNs = 0L

    private fun acquire(reader: ImageReader) {
        try {
            reader.acquireNextImage()?.let {
                // A long frame of an aborted manual sequence that arrived after the abort (#97).
                if (it.timestamp <= staleUntilNs || (staleAfterNs > 0 && it.timestamp > staleAfterNs)) {
                    it.close()
                    return
                }
                frames.add(it)
                rawArrived.value = it.timestamp
            }
        } catch (e: IllegalStateException) {
            // Every reader image is held (a capture is copying them): skip this frame.
            Log.d(TAG, "RAW frame dropped: ${e.message}")
        }
    }

    /**
     * Takes every RAW frame in the ring, with its capture result, and pauses the RAW stream so
     * the preview keeps running while the frames are held. Call [resumeRaw] once they are closed.
     * At most [limit] frames, the newest (a hot phone takes fewer, ADR-0039); the rest are closed.
     */
    fun takeFrames(limit: Int = Int.MAX_VALUE): TakenFrames = takeFramesFrom(null, limit)

    /** [takeFrames]; with [fromNs], a manual sequence's frames: those started from then on. */
    private fun takeFramesFrom(fromNs: Long?, limit: Int = Int.MAX_VALUE): TakenFrames {
        val all = frames.takeAll()
        val found = synchronized(recentResults) { all.map { recentResults[it.timestamp] } }
        // A frame without its capture result has no exposure, levels or noise model: merging it
        // would mislead the noise rule and the merge, so it is left out (never all of them).
        // Frames left in the ring from before a pause can be seconds old (measured: 7.2-7.5 s): a
        // burst is the moment of the shutter, so only frames within MAX_BURST_SPAN_NS of the newest
        // count; a manual sequence keeps its own frames, however long it ran ([framesToKeep]).
        val keep = framesToKeep(all.map { it.timestamp }, found.map { it != null }, fromNs, MAX_BURST_SPAN_NS).takeLast(limit)
        all.indices.minus(keep.toSet()).forEach { all[it].close() }
        if (keep.size < all.size) Log.w(TAG, "${all.size - keep.size} RAW frames left out (too old, or no capture result)")
        val images = keep.map { all[it] }
        val metadata = keep.map { found[it] }
        handler.post {
            val s = session ?: return@post
            val camera = device ?: return@post
            val surface = preview ?: return@post
            rawPaused = true
            try {
                // The same focus, lock and EV, so the preview does not jump while photos develop.
                s.setRepeatingRequest(streamingRequest(camera, surface, withRaw = false), results, handler)
            } catch (e: CameraAccessException) {
                Log.w(TAG, "could not pause RAW: ${e.reason}")
            } catch (e: IllegalStateException) {
                Log.w(TAG, "could not pause RAW: ${e.message}")
            }
        }
        val c = characteristics
        val offset = c?.let { gyroOffsetNs(it, images.maxOfOrNull { image -> image.timestamp }) }
        val takenAt = offset?.let { android.os.SystemClock.elapsedRealtimeNanos() + it }
        val blur =
            if (c == null || offset == null) {
                null
            } else {
                blurOf(images.map { it.timestamp }, metadata, c, images.first().width, images.first().height, offset)
            }
        return if (blur == null) TakenFrames(images, metadata, c, takenAt) else TakenFrames(images, metadata, c, takenAt, blur)
    }

    /** The gyroscope's offset to the camera's clock ([gyroToCameraOffsetNs]); null without a running gyroscope. */
    private fun gyroOffsetNs(c: CameraCharacteristics, newestNs: Long?): Long? {
        if (gyroPeriodUs == null || newestNs == null) return null
        return gyroToCameraOffsetNs(
            c.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE),
            newestNs,
            android.os.SystemClock.elapsedRealtimeNanos(),
            System.nanoTime()
        ).also { if (it == null) Log.w(TAG, "gyroscope: camera clock not matched; no blur prediction") }
    }

    /** Each frame's predicted blur ([predictedBlurPx]), computed when asked from the gyro samples then held. */
    @Suppress("LongParameterList")
    private fun blurOf(
        timestamps: List<Long>,
        results: List<TotalCaptureResult?>,
        c: CameraCharacteristics,
        width: Int,
        height: Int,
        offsetNs: Long
    ): () -> List<Float?> {
        val ring = gyroscope.ring
        return {
            val samples = ring.between(timestamps.min() - offsetNs, Long.MAX_VALUE)
            timestamps.mapIndexed { i, ts ->
                val r = results[i]
                val focal = r?.let { focalPx(c, it) }
                if (r == null || focal == null) {
                    null
                } else {
                    val exposure =
                        FrameExposure(
                            startNs = ts,
                            exposureNs = r.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: 0L,
                            skewNs = r.get(CaptureResult.SENSOR_ROLLING_SHUTTER_SKEW) ?: 0L
                        )
                    predictedBlurPx(samples, exposure, FrameOptics(focal, width, height), offsetNs)
                }
            }
        }
    }

    /** The newest RAW frame's exposure and the sensor's limits (#97); null before the first one. */
    fun exposureNow(): ExposureNow? {
        val c = characteristics ?: return null
        // The newest RAW frame's result: preview-only results (RAW paused) are not what the ring holds.
        val r = synchronized(recentResults) { recentResults[rawArrived.value] } ?: return null
        return exposureNow(c, r)
    }

    /** The phone's mean angular speed over the last [windowNs] (0.5 s), deg/s ([meanRateDegPerS]); null without a gyroscope. */
    fun motionDegPerS(windowNs: Long = MOTION_WINDOW_NS): Float? {
        if (gyroPeriodUs == null) return null
        val now = android.os.SystemClock.elapsedRealtimeNanos()
        return meanRateDegPerS(gyroscope.ring.between(now - windowNs, now), now - windowNs, now)
    }

    /**
     * Waits until the phone has turned no faster than [maxDegPerS] for [holdNs] ([stillFor]): true
     * once it has, false after [timeoutNs] or without a gyroscope (#76, Night's settle wait).
     */
    suspend fun awaitStill(maxDegPerS: Float, holdNs: Long, timeoutNs: Long): Boolean {
        if (gyroPeriodUs == null) return false
        // Only what the gyroscope reports from now on: the press is now.
        val since = android.os.SystemClock.elapsedRealtimeNanos()
        return withTimeoutOrNull(timeoutNs / NANOS_PER_MILLI) {
            while (!isStill(maxDegPerS, holdNs, since)) delay(STILL_POLL_MS)
            true
        } ?: false
    }

    private fun isStill(maxDegPerS: Float, holdNs: Long, since: Long): Boolean {
        val now = android.os.SystemClock.elapsedRealtimeNanos()
        return stillFor(gyroscope.ring.between(now - holdNs, now), maxDegPerS, holdNs, now, since)
    }

    /** The shutter ring's fill ([steadinessFill]) from the last 0.3 s of motion; null without a gyroscope or a frame. */
    fun steadiness(): Float? {
        if (gyroPeriodUs == null) return null
        val now = android.os.SystemClock.elapsedRealtimeNanos()
        val rate = meanRateDegPerS(gyroscope.ring.between(now - STEADY_WINDOW_NS, now), now - STEADY_WINDOW_NS, now)
        // The newest RAW frame often arrives before its result: keep the last exposure, or the arc blinks out.
        val e = exposureNow()?.also { steadyExposure = it } ?: steadyExposure ?: return null
        return steadinessFill(rate, e.exposureNs, e.focalPx, e.oisOn)
    }

    /** The exposure the arc last measured against; cleared when the camera closes. */
    @Volatile private var steadyExposure: ExposureNow? = null

    /**
     * Takes [count] (at most the ring's capacity) frames of [exposureNs] at [iso] after the shutter (#97,
     * ADR-0035): AE off, focus and white balance held ([manualExposure]), OIS on, the preview shown
     * from the same frames. They come back as from [takeFrames] (call [resumeRaw] once closed); no
     * frames when the sequence could not run to its end within [timeoutMs] ([runManualSequence]).
     */
    suspend fun takeManual(exposureNs: Long, iso: Int, count: Int, timeoutMs: Long, stop: ManualStop? = null): TakenFrames =
        runManualSequence(sequenceHost, exposureNs, iso, count, timeoutMs, stop)

    /** A manual sequence holds the RAW stream: [resumeRaw] waits until it ends; camera thread only. */
    private var manualActive = false

    /** The running manual sequence, ended at once when the camera closes or disconnects; camera thread only. */
    private var activeSequence: SequenceProgress? = null

    private val sequenceHost =
        object : SequenceHost {
            override val rawArrived: StateFlow<Long> get() = this@CameraController.rawArrived

            override suspend fun start(exposureNs: Long, iso: Int, count: Int, progress: SequenceProgress): Any? {
                val started = CompletableDeferred<Any?>()
                handler.post { started.complete(startManual(exposureNs, iso, count, progress)) }
                return started.await()
            }

            override fun session(): Any? = session

            override fun delivered(fromNs: Long): Int = frames.count { it.timestamp >= fromNs }

            override suspend fun abort(staleUntilNs: Long) {
                val done = CompletableDeferred<Unit>()
                handler.post {
                    staleUntilNs.takeIf { it > 0 }?.let { this@CameraController.staleUntilNs = it }
                    try {
                        session?.abortCaptures()
                    } catch (e: CameraAccessException) {
                        Log.w(TAG, "could not abort the manual sequence: ${e.reason}")
                    } catch (e: IllegalStateException) {
                        Log.w(TAG, "could not abort the manual sequence: ${e.message}")
                    }
                    frames.clear()
                    done.complete(Unit)
                }
                done.await()
            }

            override fun take(fromNs: Long): TakenFrames = takeFramesFrom(fromNs)

            override fun flush(afterNs: Long) {
                handler.post {
                    val s = session ?: return@post
                    val request = previewRequest ?: return@post
                    staleAfterNs = afterNs
                    try {
                        s.setRepeatingRequest(request, results, handler)
                    } catch (e: CameraAccessException) {
                        Log.w(TAG, "could not flush the manual sequence: ${e.reason}")
                    } catch (e: IllegalStateException) {
                        Log.w(TAG, "could not flush the manual sequence: ${e.message}")
                    }
                }
            }

            override fun finish() {
                handler.post {
                    staleAfterNs = 0L
                    manualActive = false
                    activeSequence = null
                }
            }
        }

    /**
     * Pauses RAW in the repeating request and submits the manual sequence; camera thread. Returns
     * the session it runs on, null if it could not start.
     */
    private fun startManual(exposureNs: Long, iso: Int, count: Int, progress: SequenceProgress): CameraCaptureSession? {
        // Busy (another app holds the camera, #81) or not streaming: nothing to take frames from.
        if (mutableState.value !is CameraState.Previewing) return null
        val s = session ?: return null
        val camera = device ?: return null
        val surface = preview ?: return null
        val raw = rawReader ?: return null
        val focus = synchronized(recentResults) { recentResults.values.lastOrNull() }?.get(CaptureResult.LENS_FOCUS_DISTANCE)
        return try {
            manualActive = true
            activeSequence = progress
            rawPaused = true
            s.setRepeatingRequest(streamingRequest(camera, surface, withRaw = false), results, handler)
            frames.clear()
            val builder =
                camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                    addTarget(surface)
                    addTarget(raw.surface)
                    stabilise(this)
                    meter(this)
                }
            manualExposure(builder.keys(), exposureNs, iso, focus)
            val request = builder.build()
            val callback =
                object : CameraCaptureSession.CaptureCallback() {
                    override fun onCaptureStarted(session: CameraCaptureSession, request: CaptureRequest, timestamp: Long, frame: Long) =
                        progress.started(timestamp)

                    override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) =
                        results.onCaptureCompleted(session, request, result)

                    override fun onCaptureSequenceCompleted(session: CameraCaptureSession, sequenceId: Int, frameNumber: Long) {
                        progress.completed()
                    }

                    override fun onCaptureSequenceAborted(session: CameraCaptureSession, sequenceId: Int) {
                        progress.aborted()
                    }
                }
            s.captureBurst(List(count.coerceIn(1, frames.capacity)) { request }, callback, handler)
            Log.i(TAG, "manual sequence: $count × ${exposureNs / NS_PER_MS} ms at ISO $iso")
            s
        } catch (e: CameraAccessException) {
            Log.w(TAG, "could not start the manual sequence: ${e.reason}")
            null
        } catch (e: IllegalStateException) {
            Log.w(TAG, "could not start the manual sequence: ${e.message}")
            null
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "could not start the manual sequence: ${e.message}")
            null
        }
    }

    /** Set by [useGyroscope]; null = no gyroscope wanted. */
    @Volatile private var gyroPeriodUs: Int? = null

    private val gyroscope by lazy { Gyroscope(appContext) }

    /**
     * Samples the gyroscope while the camera streams, for each frame's predicted blur (#100,
     * ADR-0030). Call when the Hardware snapshot reports a gyroscope, with its fastest rate.
     */
    fun useGyroscope(maxHz: Int) {
        val period = Gyroscope.periodUs(maxHz)
        gyroPeriodUs = period
        handler.post { if (session != null && preview != null) gyroscope.start(period) }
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
            // A manual sequence owns the ring until it ends; its own capture resumes RAW after.
            if (manualActive) return@post
            rawPaused = false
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

    /**
     * Adds (or drops) the reprocessable input and JPEG output that let [encodeJpeg] use the
     * camera's JPEG encoder (#112, ADR-0041). Off by default; an open camera is reconfigured.
     */
    fun useJpegReprocessing(on: Boolean) {
        if (reprocessor.wanted == on) return
        reprocessor.wanted = on
        handler.post { device?.takeIf { session != null }?.let { configure(it, withRaw = rawReader != null) } }
    }

    /** Why the camera would not encode a [width] × [height] image now, or null if it would. */
    fun jpegDeclines(width: Int, height: Int): String? = reprocessor.declines(width, height)

    /**
     * [yuv] encoded by the camera's JPEG encoder at [quality] through YUV reprocessing (noise
     * reduction and edge enhancement off), or why not; never throws. Blocks up to [timeoutMs]:
     * call it off the camera and main threads.
     */
    fun encodeJpeg(yuv: Yuv420, quality: Int, timeoutMs: Long = REPROCESS_TIMEOUT_MS): CameraJpeg =
        reprocessor.encode(yuv, quality, timeoutMs)

    private fun configure(camera: CameraDevice, withRaw: Boolean, withReprocess: Boolean = true) {
        session?.close()
        session = null
        finalized = false
        frames.clear()
        rawReader?.close()
        rawReader = null
        val raw = if (withRaw) rawSize() else null
        val rawPx = raw?.let { PixelSize(it.width, it.height) }
        val reprocess = if (withReprocess) reprocessor.prepare(camera.id, characteristics, rawPx) else null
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
        val outputs = listOfNotNull(previewConfig, reader?.let { OutputConfiguration(it.surface) }, reprocess?.output)
        val callback =
            object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(s: CameraCaptureSession) {
                    mark("session configured (raw=${raw != null}, reprocess=${reprocess != null})")
                    session = s
                    reprocess?.let { reprocessor.configured(s, camera, it) }
                    attachIfReady(camera)
                }

                override fun onConfigureFailed(s: CameraCaptureSession) {
                    reader?.close()
                    rawReader = null
                    if (reprocess != null) {
                        // Never lose capture to the encoder: the same session without reprocessing.
                        reprocessor.refused("the camera refused the session with reprocessing")
                        configure(camera, withRaw, withReprocess = false)
                    } else if (withRaw) {
                        // Graceful degradation: preview without the RAW ring.
                        Log.w(TAG, "RAW + preview session refused; continuing with preview only")
                        configure(camera, withRaw = false)
                    } else {
                        mutableState.value = CameraState.Failed("The camera refused the preview.")
                    }
                }
            }
        val config = SessionConfiguration(SessionConfiguration.SESSION_REGULAR, outputs, executor, callback)
        if (reprocess != null) {
            config.inputConfiguration = reprocess.input
            if (!combinationSupported(camera, config)) {
                reprocessor.refused("stream combination with reprocessing not supported")
                return configure(camera, withRaw, withReprocess = false)
            }
        }
        try {
            camera.createCaptureSession(config)
        } catch (e: CameraAccessException) {
            fail("The camera is not available: ${e.reason}.")
        }
    }

    /**
     * The camera's own check of a session with reprocessing; when it cannot answer (not
     * implemented, or the deferred preview output), the session is tried and a refusal falls back.
     */
    private fun combinationSupported(camera: CameraDevice, config: SessionConfiguration): Boolean = try {
        camera.isSessionConfigurationSupported(config)
    } catch (e: UnsupportedOperationException) {
        Log.i(TAG, "session check not available: ${e.message}")
        true
    } catch (e: IllegalArgumentException) {
        Log.i(TAG, "session check refused the query: ${e.message}")
        true
    } catch (e: CameraAccessException) {
        Log.w(TAG, "session check failed: ${e.reason}")
        false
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
            previewRequest = streamingRequest(camera, surface, withRaw = true)
            rawPaused = false
            s.setRepeatingRequest(previewRequest!!, results, handler)
            gyroPeriodUs?.let(gyroscope::start)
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
     * off: it overrides OIS and does not apply to RAW. Debug builds leave OIS off while
     * `files/ois-off` exists, read when the camera opens, for the on/off A/B (docs/tests/ois.md).
     */
    private fun stabilise(request: CaptureRequest.Builder) {
        val modes = characteristics?.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION) ?: return
        if (CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON in modes && !oisOffForTest) {
            request.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON)
        }
        request.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
        // RAW is never shading-corrected: the map comes with each frame for the core (#125).
        request.set(CaptureRequest.STATISTICS_LENS_SHADING_MAP_MODE, CameraMetadata.STATISTICS_LENS_SHADING_MAP_MODE_ON)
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
        rawPaused = false
        manualActive = false
        // A disconnect, an error or leaving the screen ends a manual sequence with no frames.
        activeSequence?.aborted()
        activeSequence = null
        lastCrop = null
        steadyExposure = null
        synchronized(recentResults) { recentResults.clear() }
        if (gyroPeriodUs != null) gyroscope.stop()
        frames.clear()
        rawReader?.close()
        rawReader = null
        reprocessor.close("camera closed")
        // Closing does not free a camera another app holds: InUse stays until it is available.
        mutableState.update { stateAfter(it, CameraEvent.Close) }
    }

    /** Sets a state from an open callback; failures are logged. */
    private fun setState(state: CameraState) {
        if (state is CameraState.Failed) Log.w(TAG, state.reason)
        mutableState.value = state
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
