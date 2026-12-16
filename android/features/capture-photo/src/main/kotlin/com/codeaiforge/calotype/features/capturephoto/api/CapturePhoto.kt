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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect
import com.codeaiforge.calotype.entities.burst.api.KeptBurst
import com.codeaiforge.calotype.entities.burst.api.KeptBursts
import com.codeaiforge.calotype.entities.burst.api.keepPeriod
import com.codeaiforge.calotype.entities.camerasession.api.PhotoAspect
import com.codeaiforge.calotype.entities.camerasession.api.photoAspect
import com.codeaiforge.calotype.entities.lens.api.LensCalibrations
import com.codeaiforge.calotype.entities.photo.api.Photo
import com.codeaiforge.calotype.entities.photo.api.PhotoLibrary
import com.codeaiforge.calotype.entities.processingrecord.api.CaptureMode
import com.codeaiforge.calotype.entities.processingrecord.api.RecordSummary
import com.codeaiforge.calotype.features.capturephoto.config.exposureAfterPress
import com.codeaiforge.calotype.features.capturephoto.lib.NextShotGate
import com.codeaiforge.calotype.features.capturephoto.lib.PlaceFinder
import com.codeaiforge.calotype.features.capturephoto.lib.blurLine
import com.codeaiforge.calotype.features.capturephoto.lib.cameraJpegEncoder
import com.codeaiforge.calotype.features.capturephoto.lib.developOrKeepOne
import com.codeaiforge.calotype.features.capturephoto.lib.exposureLine
import com.codeaiforge.calotype.features.capturephoto.lib.holdStill
import com.codeaiforge.calotype.features.capturephoto.lib.measured
import com.codeaiforge.calotype.features.capturephoto.lib.noPersonFound
import com.codeaiforge.calotype.features.capturephoto.lib.planExposure
import com.codeaiforge.calotype.features.capturephoto.lib.recordMode
import com.codeaiforge.calotype.features.capturephoto.lib.withPlace
import com.codeaiforge.calotype.shared.c2pa.ContentCredentials
import com.codeaiforge.calotype.shared.camera.CameraController
import com.codeaiforge.calotype.shared.camera.Facing
import com.codeaiforge.calotype.shared.camera.ManualStop
import com.codeaiforge.calotype.shared.camera.TakenFrames
import com.codeaiforge.calotype.shared.gl.rgbImage
import com.codeaiforge.calotype.shared.hardware.FULL_FRAMES
import com.codeaiforge.calotype.shared.hardware.HardwareProbe
import com.codeaiforge.calotype.shared.hardware.framesForThermalStatus
import com.codeaiforge.calotype.shared.hardware.thermalStatus
import com.codeaiforge.calotype.shared.lib.GeoFix
import com.codeaiforge.calotype.shared.ml.FrameModels
import com.codeaiforge.calotype.shared.nativebridge.CalotypeCore
import com.codeaiforge.calotype.shared.nativebridge.DevelopPerformance
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import uniffi.calotype_ffi.BurstExposurePlan
import uniffi.calotype_ffi.CopiedFrames
import uniffi.calotype_ffi.DevelopResult
import uniffi.calotype_ffi.FrameFaceScores
import uniffi.calotype_ffi.LensCorrection
import uniffi.calotype_ffi.MlInputs
import uniffi.calotype_ffi.MlSource
import uniffi.calotype_ffi.PhotoAspect as CoreAspect
import uniffi.calotype_ffi.ThermalReading

private const val TAG = "CalotypeCapture"

/** Debug builds log each burst's predicted blur against measured sharpness under this tag (#100). */
private const val BLUR_TAG = "CalotypeBlur"
private const val NS_PER_MS = 1e6

/** Debug builds log each burst's exposure choice under this tag (#97). */
private const val EXPOSURE_TAG = "CalotypeExposure"
private const val NS_PER_MS_LONG = 1_000_000L

/** A manual sequence may take this much longer than its frames before it is given up. */
private const val HOLD_SLACK_MS = 1_500L
private const val HEAP_SAMPLE_MS = 20L
private const val BYTES_PER_MB = 1L shl 20

/** Longer side of the review screen's single-frame "before" image, in px: enough for the screen. */
private const val BEFORE_MAX_SIDE = 1600u

/** The quick preview fills the 52 dp thumbnail at up to xxxhdpi (#95). */
private const val QUICK_SIDE = 208u

/** "normalize 562 ms, align 2159 ms (backend), …" from a ProcessingRecord. */
/** The mask-guided steps' parameters (white balance, skin tone, sharpening) and the JPEG encoder's, for on-device checks. */
private fun decisions(record: JSONObject): String {
    val steps = record.getJSONArray("steps")
    return (0 until steps.length()).map(steps::getJSONObject)
        .filter { it.getString("name") in setOf("white_balance_ccm", "tone_skin", "sharpen", "jpeg") }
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

private const val DEVELOPING = "Developing"

sealed interface CaptureStatus {
    data object Idle : CaptureStatus

    /**
     * Photos are being developed: [pending] of them, the oldest shown as [quick], a fast preview of
     * one frame (not the photo; never saved), from [since] (elapsedRealtime) (#95).
     */
    data class Working(
        val step: String,
        val pending: Int = 1,
        val quick: ImageBitmap? = null,
        val since: Long = 0,
        /** Frames in the oldest photo's burst. */
        val frames: Int = 0,
        /** The core has merged the oldest photo (it asked for the models' findings). */
        val merged: Boolean = false,
        /** How long the last develop took, by phase: the estimate for this one. */
        val expected: PhaseEnds = PhaseEnds()
    ) : CaptureStatus {
        /** Developing, no longer copying the frames out of the camera's buffers. */
        val developing: Boolean get() = step == DEVELOPING
    }

    data class Saved(
        val photo: Photo,
        val uri: Uri,
        val framesMerged: Int,
        val developMs: Long,
        /** A Portrait shot found nobody to blur around (#78): saved without blur. */
        val noPerson: Boolean = false
    ) : CaptureStatus

    data class Failed(val reason: String) : CaptureStatus

    /**
     * Frames longer than the preview's are being taken after the press (#97): the phone must stay
     * still for [ms]. Shown on the after-the-shutter status line.
     */
    data class HoldingStill(val ms: Long) : CaptureStatus {
        val caption: String get() = "Hold still · %.1f s".format(Locale.ROOT, ms / MS_PER_S)
    }
}

private const val MS_PER_S = 1000.0

/** The most frames a shot may use now: fewer when the phone is hot (ADR-0039). The status is in the record's thermal reading. */
private fun frameCap(context: Context): Int {
    val status = thermalStatus(context)
    val cap = framesForThermalStatus(status)
    if (cap < FULL_FRAMES) Log.i(TAG, "capture: thermal status $status, at most $cap frames")
    return cap
}

/**
 * Shutter → photo (overview §5.3). [capture] returns as soon as the RAW frames are taken from the
 * ring ("ready for the next shot"); copying, developing and saving run in the background, one
 * capture at a time, and survive leaving the screen. Each record names its [mode].
 */
// One shot path for Photo, Assist and Night (#76): Night's entry shares take() rather than copy it.
@Suppress("TooManyFunctions")
class CapturePhoto internal constructor(context: Context, private val camera: CameraController, private val mode: CaptureMode) {
    private val library = PhotoLibrary(context)
    private val appContext = context.applicationContext
    private val kept = KeptBursts.of(context.filesDir)
    private val lenses = LensCalibrations.of(context.filesDir)
    private val credentials = ContentCredentials(context.filesDir)

    /** The place for each shot when "Location in photos" is on (screen 18); EXIF only. */
    internal val places = PlaceFinder(appContext)

    /** The camera's calibration (#36), if it has one: straightens the photo in develop. */
    private fun lensCorrection(cameraId: String?) = lenses.get(cameraId)?.let { LensCorrection(it.k1, it.k2) }
    private val mutableStatus = MutableStateFlow<CaptureStatus>(CaptureStatus.Idle)

    /** Photos taken and not yet saved (or failed). */
    private val pending = AtomicInteger(0)
    val status: StateFlow<CaptureStatus> = mutableStatus.asStateFlow()

    private val mutableKeeps = MutableStateFlow(0)

    /**
     * Counts finished keeps of a photo's raw burst (on disk, or failed). Storage changes here, not
     * when [status] says Saved.
     */
    val keeps: StateFlow<Int> = mutableKeeps.asStateFlow()

    /** The last develop's phase times, the estimate for the next one's progress. */
    @Volatile private var expected = PhaseEnds()

    private val gate = NextShotGate(appContext)

    /**
     * True while another shot must wait for memory (ADR-0031): a photo is developing and the
     * system has less than one develop's peak to spare. The shutter is off meanwhile.
     */
    val nextShotWaits: StateFlow<Boolean> = gate.waits

    init {
        // Compiling the models takes seconds the first time: do it while the user frames the shot.
        // A failure here is logged and retried at capture, where analyse() falls back without them.
        // The GPU self-test (once per process) too, so the first develop does not wait for it (#93).
        worker.launch {
            FrameModels.warmUp(appContext)
            CalotypeCore.capabilities()
        }
        // Each frame's blur from the gyroscope (#100), when the Hardware snapshot has one (ADR-0029).
        sampling.launch {
            val sensors = HardwareProbe.get(appContext).sensors
            if (sensors.gyroscope) camera.useGyroscope(sensors.gyroscopeMaxHz)
        }
    }

    private val debug = appContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    /** The camera's JPEG encoder (#112, ADR-0041), or null: off by default (config/HardwareJpeg.kt). */
    private val hardwareJpeg = cameraJpegEncoder(camera, appContext.filesDir, debug)

    /** True while frames are being taken after the press; another shutter press waits for it. */
    @Volatile private var holding = false

    /**
     * Takes the frames; false if the ring was empty or the shot has to wait for memory (ADR-0031).
     * Cheap enough for the 150 ms budget. In dim light with a steady hand the frames are taken
     * after the press instead (#97): this returns at once and the status says "Hold still".
     * [portrait] is the f-number of the portrait look (#78), given in Portrait mode.
     */
    fun capture(portrait: Float? = null): Boolean {
        if (holding || !gate.fits(pending.get())) return false
        // The arc at the press, to sort bursts by it (docs/tests/steadiness.md).
        if (debug) Log.i(EXPOSURE_TAG, "press: steadiness=${camera.steadiness()}")
        val start = SystemClock.elapsedRealtimeNanos()
        val plan = planExposure(camera, exposureAfterPress(appContext))
        if (plan?.afterPress != true) return take(camera.takeFrames(frameCap(appContext)), plan, start, portrait = portrait)
        // Dim and steady (#97): the planned frames after the press, "Hold still" meanwhile, then
        // developed as usual (the same merge fallback, #83).
        holding = true
        val ms = plan.frames.toLong() * plan.exposureNs.toLong() / NS_PER_MS_LONG
        mutableStatus.value = CaptureStatus.HoldingStill(ms)
        sampling.launch {
            val start = SystemClock.elapsedRealtimeNanos()
            try {
                holdStill(
                    take = { camera.takeManual(plan.exposureNs.toLong(), plan.iso.toInt(), plan.frames.toInt(), ms + HOLD_SLACK_MS) },
                    resumeRaw = camera::resumeRaw,
                    failed = { mutableStatus.value = CaptureStatus.Failed("Could not take the photo. Try again.") },
                    taken = { take(it, plan, start, portrait = portrait) }
                )
            } finally {
                holding = false
            }
        }
        return true
    }

    /**
     * Night's press (#76): holds the camera from the press, through the settle wait, until
     * [releaseNight], so no other shot starts meanwhile; false when one is in progress or memory
     * is short (ADR-0031).
     */
    @Synchronized
    internal fun acquireNight(): Boolean {
        if (holding || !gate.fits(pending.get())) return false
        holding = true
        return true
    }

    internal fun releaseNight() {
        holding = false
    }

    /**
     * Night's frames (#76): [plan]'s sequence, ended early by [stop], developed like any shot after
     * the press. Returns the frames handed to develop; 0 when none were (aborted, timed out, too
     * few after a Stop), RAW then resumed. Without manual exposure, the ring as Photo does.
     */
    internal suspend fun night(plan: BurstExposurePlan, timeoutMs: Long, stop: ManualStop): Int {
        val start = SystemClock.elapsedRealtimeNanos()
        if (!plan.afterPress) {
            val taken = camera.takeFrames(frameCap(appContext))
            return taken.count.takeIf { take(taken, plan, start, CaptureMode.Night) } ?: 0
        }
        // The hold is Night's own, from the press (acquireNight).
        var kept = 0
        holdStill(
            take = { camera.takeManual(plan.exposureNs.toLong(), plan.iso.toInt(), plan.frames.toInt(), timeoutMs, stop) },
            resumeRaw = camera::resumeRaw,
            failed = {},
            taken = {
                kept = it.count
                take(it, asTaken(plan, it.count, stop.stopped), start, CaptureMode.Night)
            }
        )
        return kept
    }

    private fun take(
        taken: TakenFrames,
        plan: BurstExposurePlan?,
        start: Long,
        mode: CaptureMode = this.mode,
        portrait: Float? = null
    ): Boolean {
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
        // What the frames were, from their results (the record keeps this, not the plan; #97).
        val exposure = plan?.let { measured(it, taken.exposuresNs, taken.isos) }
        if (debug && exposure != null) Log.i(EXPOSURE_TAG, exposureLine(exposure))
        val waiting = pending.incrementAndGet()
        mutableStatus.update {
            (it as? CaptureStatus.Working)?.copy(pending = waiting)
                ?: CaptureStatus.Working(
                    "Copying frames",
                    waiting,
                    since = SystemClock.elapsedRealtime(),
                    frames = taken.count,
                    expected = expected
                )
        }
        if (waiting == 1) gate.watch(sampling) { pending.get() }
        val shutterAt = SystemClock.elapsedRealtime()
        // The latest place already known, if fresh: never waits for one.
        val place = places.fixAt(SystemClock.elapsedRealtimeNanos())
        // The zoom shown and the shape chosen when the shutter was pressed (#71, #73), and the exposure (#97).
        val framing = Framing(camera.cropZoom.value, photoAspect(appContext).core(), exposure, recordMode(mode, portrait), portrait)
        worker.launch { process(taken, shutterAt, place, framing) }
        return true
    }

    private fun process(taken: TakenFrames, shutterAt: Long, place: GeoFix?, framing: Framing) {
        try {
            val t0 = SystemClock.elapsedRealtime()
            // Before the images close: how long before the shutter each frame started (#100's log).
            val beforeShutterMs = taken.takenAtNs?.let { at -> taken.timestampsNs.map { (at - it) / NS_PER_MS } }
            val copied = taken.use(::ingest)
            camera.resumeRaw()
            val copiedAt = SystemClock.elapsedRealtime()
            // The app is portrait-only: the sensor orientation turns the image upright.
            val rotation = camera.sensorOrientation.toUShort()
            val quick = runCatching {
                copied.preview(QUICK_SIDE, rotation).let { rgbImage(it.width.toInt(), it.height.toInt(), it.rgb) }
            }.getOrNull()
            Log.i(TAG, "capture: first image after ${SystemClock.elapsedRealtime() - shutterAt} ms")
            val t1 = SystemClock.elapsedRealtime()
            mutableStatus.value = CaptureStatus.Working(DEVELOPING, pending.get(), quick, t1, taken.count, expected = expected)
            copied.use { frames ->
                // The core asks for the models' findings after merge and demosaic: the card's one real signal.
                // Selfies: the reference is the frame with open eyes and the sharpest face (#129).
                val eyes = camera.facing.value == Facing.Front
                val ml = FrameModels.analyseLater(appContext, frames, rotation, eyes).onAsked {
                    mutableStatus.update { (it as? CaptureStatus.Working)?.copy(merged = true) ?: it }
                }
                val lens = lensCorrection(camera.selected.value)
                val (result, peakHeap) =
                    withPeakNativeHeap {
                        DevelopPerformance.run(appContext) { thermal ->
                            developOrKeepOne(frames, rotation, ml, lens, framing, thermal)
                        }
                    }
                val t2 = SystemClock.elapsedRealtime()
                // One frame kept after a failed develop (#83): neither its phases nor a "before".
                val keptOne = RecordSummary.parse(result.recordJson)?.mergeFailed != null
                if (!keptOne) expected = PhaseEnds.of(result.recordJson, t2 - t1)
                val photo = Photo.takenNow()
                // The place goes into the EXIF before signing, so the signature covers it (ADR-0023).
                val (placed, record) = withPlace(result.jpeg, framing.mode.writeInto(result.recordJson), place, appContext.cacheDir)
                val (jpeg, recordJson) = credentials.attach(placed, record)
                val uri = library.add(photo, jpeg, recordJson)
                val saveMs = SystemClock.elapsedRealtime() - t2
                report(result.recordJson, copiedAt - t0, t2 - t1, result.coreMs, saveMs, result.width, result.height, peakHeap)
                if (debug) Log.i(BLUR_TAG, blurLine(photo.name, JSONObject(result.recordJson), beforeShutterMs))
                pending.decrementAndGet()
                val noPerson = noPersonFound(RecordSummary.parse(result.recordJson))
                mutableStatus.value =
                    CaptureStatus.Saved(photo, uri, JSONObject(result.recordJson).getInt("frames_merged"), t2 - t1, noPerson)
                if (!keptOne) saveBefore(frames, photo, result.recordJson, rotation, framing)
                keepBurst(frames, photo, rotation, JSONObject(result.recordJson))
            }
        } catch (
            // Any failure (camera, core, storage) must resume RAW and tell the user.
            @Suppress("TooGenericExceptionCaught") e: Exception
        ) {
            Log.w(TAG, "capture failed", e)
            camera.resumeRaw()
            pending.decrementAndGet()
            mutableStatus.value = CaptureStatus.Failed("Could not save the photo: ${e.message}")
        }
    }

    /**
     * The merged photo or, when the frames could not be developed together (the core's error, a
     * panic), the sharpest frame alone, so the shot is never lost (#83, ADR-0037). The record's
     * "merge_fallback" step names the failure's class; the core's own text stays in the log.
     */
    @Suppress("LongParameterList")
    private fun developOrKeepOne(
        frames: CopiedFrames,
        rotation: UShort,
        ml: MlSource,
        lens: LensCorrection?,
        framing: Framing,
        thermal: ThermalReading
    ): DevelopResult = developOrKeepOne(
        develop = {
            frames.develop(rotation, ml, lens, framing.zoom, framing.aspect, thermal, framing.exposure, hardwareJpeg, framing.portrait)
        },
        fallback = { reason ->
            frames.developFallback(reason, rotation, lens, framing.zoom, framing.aspect, thermal, framing.exposure, hardwareJpeg)
        },
        failed = { Log.w(TAG, "develop failed; keeping the sharpest frame", it) }
    )

    /**
     * The review screen's "before": the reference frame developed alone, small. Runs after the
     * photo is saved; if it fails, only the comparison is missing.
     */
    private fun saveBefore(frames: CopiedFrames, photo: Photo, recordJson: String, rotation: UShort, framing: Framing) {
        try {
            val reference = RecordSummary.parse(recordJson)?.referenceIndex ?: 0
            // Cropped and shaped like the photo, so the comparison lines up.
            library.addBefore(photo, frames.developSingle(reference.toUInt(), rotation, framing.zoom, BEFORE_MAX_SIDE, framing.aspect).jpeg)
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception
        ) {
            Log.w(TAG, "before image failed", e)
        }
    }

    /**
     * Keeps the RAW burst for re-developing (ADR-0011), zstd-compressed, and drops bursts older
     * than the chosen keep period (screen 28). If it fails, only re-developing this photo is lost.
     */
    private fun keepBurst(frames: CopiedFrames, photo: Photo, rotation: UShort, record: JSONObject) {
        try {
            // Exclusive: "free kept raw frames" must not delete a burst that is being written.
            kept.exclusive {
                val dir = kept.newDir(photo.name)
                val bytes = frames.keepBurst(dir.path)
                kept.saved(
                    KeptBurst(
                        photo = photo.name,
                        dir = dir,
                        frames = frames.count().toInt(),
                        bytes = bytes.toLong(),
                        keptAt = System.currentTimeMillis(),
                        rotation = rotation.toInt(),
                        device = record.getString("device"),
                        cameraId = camera.selected.value,
                        pipelineVersion = record.getString("pipeline_version")
                    )
                )
                Log.i(
                    TAG,
                    "capture: kept ${frames.count()} frames, ${bytes.toLong() / BYTES_PER_MB} MB; pruned ${kept.prune(
                        keepPeriod(appContext)
                    )}"
                )
            }
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception
        ) {
            Log.w(TAG, "keeping the burst failed", e)
        } finally {
            mutableKeeps.update { it + 1 }
        }
    }

    @Suppress("LongParameterList")
    private fun report(
        recordJson: String,
        copyMs: Long,
        developMs: Long,
        coreMs: Double,
        saveMs: Long,
        width: UInt,
        height: UInt,
        peakHeap: Long
    ) {
        val record = JSONObject(recordJson)
        val steps = record.getJSONArray("steps")
        val stepsMs = (0 until steps.length()).sumOf { steps.getJSONObject(it).getDouble("duration_ms") }
        Log.i(TAG, "capture: steps " + stepSummary(record))
        Log.i(TAG, "capture: decisions " + decisions(record))
        Log.i(TAG, "capture: ${CalotypeCore.capabilities()}")
        Log.i(
            TAG,
            "capture: copied in $copyMs ms, developed ${width}x$height from ${record.getInt("frames_merged")} frames " +
                "in $developMs ms, saved in $saveMs ms; peak native heap ${peakHeap / BYTES_PER_MB} MB"
        )
        // Where the develop time went (#93): the record's steps, the core between them, the FFI hand-over.
        Log.i(
            TAG,
            "capture: develop %d ms = steps %.0f ms + core between steps %.0f ms + FFI and Kotlin %.0f ms".format(
                developMs,
                stepsMs,
                coreMs - stepsMs,
                developMs - coreMs
            )
        )
    }

    private fun ingest(taken: TakenFrames): CopiedFrames {
        // The record's device names the camera too: "Xiaomi … · back camera, 0.6× (16 mm)".
        val choice = camera.backChoices.find { it.id == camera.selected.value }?.takeIf { camera.facing.value == Facing.Back }
        val lens = choice?.let { ", %.2f× (%d mm)".format(Locale.ROOT, it.zoom, it.equivalentMm) }.orEmpty()
        return CalotypeCore.ingest(taken, "${Build.MANUFACTURER} ${Build.MODEL} · ${camera.facing.value.name.lowercase()} camera$lens")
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
        /** One develop at a time across the app (re-develop shares it), outliving the screen. */
        val worker = CalotypeCore.queue
        val sampling = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}

/** The capture for a camera screen; while the screen is started it also follows the place (if on). */
@Composable
fun rememberCapturePhoto(camera: CameraController, mode: CaptureMode = CaptureMode.Photo): CapturePhoto {
    val context = LocalContext.current.applicationContext
    val capture = remember(camera, mode) { CapturePhoto(context, camera, mode) }
    LifecycleStartEffect(capture) {
        capture.places.start()
        onStopOrDispose { capture.places.stop() }
    }
    return capture
}

/** This source, calling [asked] each time the core asks it for the models' findings. */
private fun MlSource.onAsked(asked: () -> Unit) = object : MlSource {
    override fun get(): MlInputs? {
        asked()
        return this@onAsked.get()
    }

    override fun frameFaces(): FrameFaceScores? = this@onAsked.frameFaces()
}

/**
 * The viewfinder zoom (crop step) and chosen shape (aspect_crop step) at the shutter, and the
 * frames' exposure plan for the record (#97), the mode the record names (Night's own, #76) and
 * the portrait look's f-number (#78).
 */
private class Framing(
    val zoom: Float,
    val aspect: CoreAspect,
    val exposure: BurstExposurePlan? = null,
    val mode: CaptureMode,
    val portrait: Float? = null
)

/** The shape for the core's develop (its aspect_crop step). */
internal fun PhotoAspect.core() = CoreAspect(long.toUInt(), short.toUInt())
