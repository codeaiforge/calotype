// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.camprobe

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.ImageFormat
import android.view.WindowInsets
import android.widget.HorizontalScrollView
import android.graphics.Typeface
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraCharacteristics.*
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.DngCreator
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.hardware.camera2.params.StreamConfigurationMap
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Size
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executor
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

/**
 * CamProbe — answers "what can a normal third-party app do with this phone's cameras?"
 *
 * STATIC: everything the camera framework advertises (ids, hidden ids, physical lenses,
 *         capabilities, formats, sizes, fps, vendor tags, extensions).
 * LIVE:   actually tries it (max JPEG, RAW->DNG, manual exposure honoured, long exposure,
 *         burst fps, 108MP max-res mode, opening every lens).
 *
 * Report + sample images: /sdcard/Android/data/com.codeaiforge.camprobe/files/
 */
class MainActivity : Activity() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var cm: CameraManager
    private lateinit var out: TextView
    private val report = StringBuilder()
    private val verdict = linkedMapOf<String, String>()
    private val bgThread = HandlerThread("camprobe").apply { start() }
    private val bg = Handler(bgThread.looper)
    private val bgExec = Executor { bg.post(it) }
    private val outDir by lazy { getExternalFilesDir(null)!! }
    private val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
    private var busy = false

    class Skip(msg: String) : Exception(msg)

    // ---------------------------------------------------------------- UI

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cm = getSystemService(CameraManager::class.java)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(18, 18, 18))
            // Android 15 (targetSdk 35) forces edge-to-edge: keep content out from under status bar / camera cutout
            setOnApplyWindowInsetsListener { v, insets ->
                val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(b.left + 24, b.top + 24, b.right + 24, b.bottom + 24)
                insets
            }
        }
        val row = LinearLayout(this)
        fun btn(t: String, f: () -> Unit) =
            row.addView(Button(this).apply { text = t; setOnClickListener { f() } })
        btn("1. Static") { job { staticProbe() } }
        btn("2. Live") { job { liveTests() } }
        btn("13. GPU") { job { gpuTest(); log("GPU verdict: ${verdict["GPU"] ?: "failed (see above)"}") } }
        btn("Run all") { job { staticProbe(); liveTests() } }
        btn("Share") { share() }
        out = TextView(this).apply {
            typeface = Typeface.MONOSPACE; textSize = 10f; setTextIsSelectable(true); setTextColor(Color.rgb(220, 220, 220))
        }
        root.addView(HorizontalScrollView(this).apply { addView(row) })
        root.addView(ScrollView(this).apply { addView(out) }, LinearLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        setContentView(root)
        log("CamProbe ready on ${Build.MANUFACTURER} ${Build.MODEL}. Press 'Run all' (takes ~1 min).")

        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.CAMERA), 1)
    }

    override fun onDestroy() {
        scope.cancel(); bgThread.quitSafely(); super.onDestroy()
    }

    private fun job(block: suspend () -> Unit) {
        if (busy) return
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), 1); return
        }
        busy = true
        scope.launch {
            try { block() } catch (e: Throwable) { log("!! aborted: $e") }
            finally {
                busy = false
                saveReport()
            }
        }
    }

    private fun log(s: String) {
        report.appendLine(s); out.append(s + "\n")
    }

    private suspend fun saveReport() = withContext(Dispatchers.IO) {
        File(outDir, "camprobe_$stamp.txt").writeText(report.toString())
    }.also { log("\n(report saved: ${outDir.absolutePath}/camprobe_$stamp.txt)") }

    private fun share() {
        val txt = report.toString().let { if (it.length > 90_000) it.take(90_000) + "\n...[truncated, see file]" else it }
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"; putExtra(Intent.EXTRA_TEXT, txt); putExtra(Intent.EXTRA_SUBJECT, "CamProbe ${Build.MODEL}")
        }, "Share report"))
    }

    // ---------------------------------------------------------------- names

    private fun levelName(l: Int?) = when (l) {
        0 -> "LIMITED"; 1 -> "FULL"; 2 -> "LEGACY"; 3 -> "LEVEL_3"; 4 -> "EXTERNAL"; else -> "?$l"
    }

    private val capNames = mapOf(
        0 to "BACKWARD_COMPATIBLE", 1 to "MANUAL_SENSOR", 2 to "MANUAL_POST_PROCESSING", 3 to "RAW",
        4 to "PRIVATE_REPROCESSING", 5 to "READ_SENSOR_SETTINGS", 6 to "BURST_CAPTURE", 7 to "YUV_REPROCESSING",
        8 to "DEPTH_OUTPUT", 9 to "CONSTRAINED_HIGH_SPEED_VIDEO", 10 to "MOTION_TRACKING",
        11 to "LOGICAL_MULTI_CAMERA", 12 to "MONOCHROME", 13 to "SECURE_IMAGE_DATA", 14 to "SYSTEM_CAMERA",
        15 to "OFFLINE_PROCESSING", 16 to "ULTRA_HIGH_RESOLUTION_SENSOR", 17 to "REMOSAIC_REPROCESSING",
        18 to "DYNAMIC_RANGE_TEN_BIT", 19 to "STREAM_USE_CASE", 20 to "COLOR_SPACE_PROFILES"
    )

    private fun fmtName(f: Int) = when (f) {
        ImageFormat.JPEG -> "JPEG"; ImageFormat.YUV_420_888 -> "YUV_420_888"
        ImageFormat.RAW_SENSOR -> "RAW_SENSOR"; ImageFormat.RAW10 -> "RAW10"; ImageFormat.RAW12 -> "RAW12"
        ImageFormat.RAW_PRIVATE -> "RAW_PRIVATE"; ImageFormat.PRIVATE -> "PRIVATE"; ImageFormat.HEIC -> "HEIC"
        ImageFormat.DEPTH16 -> "DEPTH16"; ImageFormat.DEPTH_POINT_CLOUD -> "DEPTH_PC"; ImageFormat.Y8 -> "Y8"
        ImageFormat.YCBCR_P010 -> "P010"; else -> "0x" + Integer.toHexString(f)
    }

    private fun mp(s: Size?) = if (s == null) "-" else "%.1f".format(s.width.toLong() * s.height / 1e6)
    private fun area(s: Size) = s.width.toLong() * s.height

    // ---------------------------------------------------------------- camera id discovery

    data class Ids(val listed: List<String>, val hidden: List<String>, val physicalOnly: List<String>) {
        val all get() = (listed + hidden + physicalOnly).distinct()
    }

    private fun discoverIds(): Ids {
        val listed = cm.cameraIdList.toList()
        val hidden = (0..63).map { it.toString() }.filter { it !in listed }.filter {
            try { cm.getCameraCharacteristics(it); true } catch (_: Exception) { false }
        }
        val phys = (listed + hidden).flatMap {
            try { cm.getCameraCharacteristics(it).physicalCameraIds } catch (_: Exception) { emptySet() }
        }.filter { it !in listed && it !in hidden }.distinct()
        return Ids(listed, hidden, phys)
    }

    private fun chars(id: String) = cm.getCameraCharacteristics(id)
    private fun caps(c: CameraCharacteristics) = c[REQUEST_AVAILABLE_CAPABILITIES]?.toSet() ?: emptySet()

    private fun mainBackId(): String? = cm.cameraIdList.filter {
        chars(it)[LENS_FACING] == CameraMetadata.LENS_FACING_BACK
    }.maxByOrNull { chars(it)[SENSOR_INFO_PIXEL_ARRAY_SIZE]?.let { s -> area(s) } ?: 0L }

    // ---------------------------------------------------------------- STATIC

    private suspend fun staticProbe() = withContext(Dispatchers.Main) {
        log("############ CAMPROBE STATIC  ${Date()}")
        log("Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE}/${Build.PRODUCT})")
        log("Android ${Build.VERSION.RELEASE} SDK ${Build.VERSION.SDK_INT}  build=${Build.DISPLAY}  SoC=${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}")
        val ids = withContext(Dispatchers.Default) { discoverIds() }
        log("cameraIdList (what apps normally see): ${ids.listed}")
        log("hidden ids readable by probing 0..63:  ${ids.hidden}")
        log("physical-only ids (inside logical cams): ${ids.physicalOnly}")
        try { log("concurrent camera sets: ${cm.concurrentCameraIds}") } catch (e: Exception) { log("concurrent: n/a $e") }
        log("FEATURE_CAMERA_CONCURRENT=${packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_CONCURRENT)}")
        verdict["Cameras listed to apps"] = ids.listed.toString()
        verdict["Hidden/physical ids found"] = (ids.hidden + ids.physicalOnly).toString()

        for (id in ids.all) {
            val tag = when (id) { in ids.listed -> "listed"; in ids.hidden -> "HIDDEN"; else -> "physical" }
            describe(id, tag)
        }
    }

    private fun describe(id: String, tag: String) {
        val c = try { chars(id) } catch (e: Exception) { log("\n=== $id: cannot read ($e)"); return }
        log("\n=================== Camera $id [$tag] ===================")
        val facing = when (c[LENS_FACING]) { 0 -> "FRONT"; 1 -> "BACK"; 2 -> "EXTERNAL"; else -> "?" }
        log("facing=$facing  hwLevel=${levelName(c[INFO_SUPPORTED_HARDWARE_LEVEL])}")
        log("capabilities=${caps(c).map { capNames[it] ?: "?$it" }}")
        if (c.physicalCameraIds.isNotEmpty()) log("physicalIds=${c.physicalCameraIds}")

        val focal = c[LENS_INFO_AVAILABLE_FOCAL_LENGTHS]
        val phys = c[SENSOR_INFO_PHYSICAL_SIZE]
        val eq = if (focal != null && phys != null) {
            val diag = sqrt(phys.width * phys.width + phys.height * phys.height)
            focal.joinToString { "%.0f".format(it * 43.27f / diag) } + "mm-eq"
        } else "?"
        log("focal=${focal?.joinToString()}mm ($eq)  aperture=f/${c[LENS_INFO_AVAILABLE_APERTURES]?.joinToString()}")
        log("sensorPhys=${phys}mm  pixelArray=${c[SENSOR_INFO_PIXEL_ARRAY_SIZE]} (${mp(c[SENSOR_INFO_PIXEL_ARRAY_SIZE])}MP)  active=${c[SENSOR_INFO_ACTIVE_ARRAY_SIZE]}")
        if (Build.VERSION.SDK_INT >= 31) c[SENSOR_INFO_PIXEL_ARRAY_SIZE_MAXIMUM_RESOLUTION]?.let {
            log("pixelArray MAX-RES mode=$it (${mp(it)}MP)")
        }
        c[SENSOR_INFO_EXPOSURE_TIME_RANGE]?.let { log("exposure=${it.lower / 1e6}ms .. ${it.upper / 1e6}ms") }
        log("ISO=${c[SENSOR_INFO_SENSITIVITY_RANGE]}  maxAnalogISO=${c[SENSOR_MAX_ANALOG_SENSITIVITY]}")
        log("OIS modes=${c[LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION]?.toList()} (1=ON available)  videoStab=${c[CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES]?.toList()}")
        val minFocus = c[LENS_INFO_MINIMUM_FOCUS_DISTANCE]
        log("minFocus=${if (minFocus != null && minFocus > 0) "%.1fcm".format(100f / minFocus) else "fixed-focus"}  zoomRatio=${c[CONTROL_ZOOM_RATIO_RANGE]}")
        log("CFA=${c[SENSOR_INFO_COLOR_FILTER_ARRANGEMENT]} whiteLevel=${c[SENSOR_INFO_WHITE_LEVEL]} colorMatrix=${c[SENSOR_COLOR_TRANSFORM1] != null} lensDistortion=${c[LENS_DISTORTION]?.joinToString { "%.4f".format(it) }}")
        log("noiseReductionModes=${c[NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES]?.toList()}  edgeModes=${c[EDGE_AVAILABLE_EDGE_MODES]?.toList()}")
        log("pipelineDepth=${c[REQUEST_PIPELINE_MAX_DEPTH]} partialResults=${c[REQUEST_PARTIAL_RESULT_COUNT]} syncLatency=${c[SYNC_MAX_LATENCY]}")

        c[SCALER_STREAM_CONFIGURATION_MAP]?.let { dumpMap("standard", it) }
        if (Build.VERSION.SDK_INT >= 31) c[SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION]?.let { dumpMap("MAX-RES pixel mode", it) }

        val vChar = c.keys.map { it.name }.filterNot { it.startsWith("android.") }
        val vReq = c.availableCaptureRequestKeys.map { it.name }.filterNot { it.startsWith("android.") }
        val vRes = c.availableCaptureResultKeys.map { it.name }.filterNot { it.startsWith("android.") }
        log("vendor tags exposed: characteristics=${vChar.size} request=${vReq.size} result=${vRes.size}")
        vChar.take(60).forEach { log("    char: $it") }
        vReq.take(120).forEach { log("    req:  $it") }

        try {
            val ext = cm.getCameraExtensionCharacteristics(id).supportedExtensions.map {
                when (it) { 0 -> "AUTOMATIC"; 1 -> "FACE_RETOUCH"; 2 -> "BOKEH"; 3 -> "HDR"; 4 -> "NIGHT"; else -> "?$it" }
            }
            log("CameraX/Camera2 vendor extensions: ${ext.ifEmpty { listOf("none") }}")
        } catch (e: Exception) { log("extensions: n/a (${e.javaClass.simpleName})") }
    }

    private fun dumpMap(label: String, m: StreamConfigurationMap) {
        log("  streams [$label]:")
        for (f in m.outputFormats) {
            val sizes = (try { m.getOutputSizes(f) } catch (_: Exception) { null } ?: emptyArray()).sortedByDescending { area(it) }
            val hi = (try { m.getHighResolutionOutputSizes(f) } catch (_: Exception) { null } ?: emptyArray()).sortedByDescending { area(it) }
            val top = sizes.firstOrNull()
            val fps = top?.let {
                try { val d = m.getOutputMinFrameDuration(f, it); if (d > 0) "%.1f".format(1e9 / d) else "?" } catch (_: Exception) { "?" }
            }
            log("    %-12s max=%s (%sMP) @%sfps  [%d sizes]%s".format(
                fmtName(f), top, mp(top), fps, sizes.size,
                if (hi.isNotEmpty()) "  highRes(slow)=${hi.take(3)} (${mp(hi.first())}MP)" else ""
            ))
        }
    }

    // ---------------------------------------------------------------- camera helpers

    @SuppressLint("MissingPermission")
    private suspend fun open(id: String): CameraDevice = suspendCancellableCoroutine { cont ->
        cm.openCamera(id, bgExec, object : CameraDevice.StateCallback() {
            override fun onOpened(d: CameraDevice) { if (cont.isActive) cont.resume(d) else d.close() }
            override fun onDisconnected(d: CameraDevice) {
                d.close(); if (cont.isActive) cont.resumeWithException(IllegalStateException("disconnected"))
            }
            override fun onError(d: CameraDevice, e: Int) {
                d.close(); if (cont.isActive) cont.resumeWithException(IllegalStateException("open error code $e"))
            }
        })
    }

    private suspend fun <T> withCam(id: String, block: suspend (CameraDevice) -> T): T {
        val d = open(id)
        try { return block(d) } finally { d.close() }
    }

    private suspend fun session(
        dev: CameraDevice, outs: List<OutputConfiguration>, params: CaptureRequest? = null
    ): CameraCaptureSession =
        suspendCancellableCoroutine { cont ->
            val cfg = SessionConfiguration(SessionConfiguration.SESSION_REGULAR, outs, bgExec,
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(s: CameraCaptureSession) { if (cont.isActive) cont.resume(s) }
                    override fun onConfigureFailed(s: CameraCaptureSession) {
                        if (cont.isActive) cont.resumeWithException(IllegalStateException("session configure FAILED (stream combo rejected)"))
                    }
                })
            if (params != null) cfg.sessionParameters = params
            dev.createCaptureSession(cfg)
        }

    /** Sets a MediaTek vendor tag whose exact type we don't know (int32 or byte). */
    private fun CaptureRequest.Builder.setVendorFlag(name: String, on: Boolean): String = try {
        set(CaptureRequest.Key(name, IntArray::class.java), intArrayOf(if (on) 1 else 0)); "int32"
    } catch (e: Exception) {
        try { set(CaptureRequest.Key(name, ByteArray::class.java), byteArrayOf(if (on) 1 else 0)); "byte" }
        catch (e2: Exception) { "unsettable(${e2.javaClass.simpleName})" }
    }

    private fun TotalCaptureResult.vendorValue(name: String): String =
        try { get(CaptureResult.Key(name, IntArray::class.java))?.toList()?.toString() ?: "absent" }
        catch (_: Exception) {
            try { get(CaptureResult.Key(name, ByteArray::class.java))?.toList()?.toString() ?: "absent" }
            catch (e: Exception) { "unreadable(${e.javaClass.simpleName})" }
        }

    private suspend fun CameraCaptureSession.shoot(req: CaptureRequest): TotalCaptureResult =
        suspendCancellableCoroutine { cont ->
            capture(req, object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(s: CameraCaptureSession, r: CaptureRequest, res: TotalCaptureResult) {
                    if (cont.isActive) cont.resume(res)
                }
                override fun onCaptureFailed(s: CameraCaptureSession, r: CaptureRequest, f: CaptureFailure) {
                    if (cont.isActive) cont.resumeWithException(IllegalStateException("capture failed, reason=${f.reason}"))
                }
            }, bg)
        }

    /** ImageReader whose images are pushed into a channel. */
    private fun reader(size: Size, fmt: Int, max: Int = 3): Pair<ImageReader, Channel<Image>> {
        val r = ImageReader.newInstance(size.width, size.height, fmt, max)
        val ch = Channel<Image>(Channel.UNLIMITED)
        r.setOnImageAvailableListener({ rr ->
            try { rr.acquireNextImage()?.let { if (ch.trySend(it).isFailure) it.close() } } catch (_: Exception) {}
        }, bg)
        return r to ch
    }

    /** Small YUV stream that just drops frames (used as "preview" for 3A convergence). */
    private fun sink(size: Size, counter: AtomicInteger? = null, max: Int = 4): ImageReader =
        ImageReader.newInstance(size.width, size.height, ImageFormat.YUV_420_888, max).apply {
            setOnImageAvailableListener({ rr ->
                try { rr.acquireNextImage()?.close(); counter?.incrementAndGet() } catch (_: Exception) {}
            }, bg)
        }

    private fun smallYuv(m: StreamConfigurationMap): Size =
        m.getOutputSizes(ImageFormat.YUV_420_888).filter { area(it) <= 1920L * 1080 }
            .minByOrNull { abs(area(it) - 640L * 480) } ?: Size(640, 480)

    private fun largest(m: StreamConfigurationMap, fmt: Int, includeHighRes: Boolean = true): Size? {
        val a = (m.getOutputSizes(fmt) ?: emptyArray()).toList()
        val b = if (includeHighRes) (m.getHighResolutionOutputSizes(fmt) ?: emptyArray()).toList() else emptyList()
        return (a + b).maxByOrNull { area(it) }
    }

    private suspend fun warm(dev: CameraDevice, s: CameraCaptureSession, prev: ImageReader, ms: Long = 1200) {
        s.setRepeatingRequest(dev.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply { addTarget(prev.surface) }.build(), null, bg)
        delay(ms)
    }

    private suspend fun Image.bytes(): ByteArray = withContext(Dispatchers.Default) {
        val b = planes[0].buffer; ByteArray(b.remaining()).also { b.get(it) }
    }

    private suspend fun test(name: String, timeoutMs: Long = 25_000, block: suspend () -> String) {
        log("\n[TEST] $name")
        try {
            val r = withTimeout(timeoutMs) { block() }
            log("  PASS  $r")
        } catch (e: Skip) {
            log("  SKIP  ${e.message}")
        } catch (e: Throwable) {
            log("  FAIL  ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    // ---------------------------------------------------------------- LIVE

    private suspend fun liveTests() {
        val back = mainBackId() ?: run { log("No back camera listed"); return }
        val c = chars(back)
        val m = c[SCALER_STREAM_CONFIGURATION_MAP]!!
        val cap = caps(c)
        log("\n############ CAMPROBE LIVE on main back camera id=$back ${Date()}")

        // 1. biggest JPEG (incl. "high resolution" slow sizes, where 108MP often hides)
        test("Largest JPEG still (standard pixel mode)") {
            val size = largest(m, ImageFormat.JPEG) ?: throw Skip("no JPEG output")
            withCam(back) { dev ->
                val prev = sink(smallYuv(m))
                val (r, ch) = reader(size, ImageFormat.JPEG, 2)
                val s = session(dev, listOf(OutputConfiguration(prev.surface), OutputConfiguration(r.surface)))
                warm(dev, s, prev)
                val t0 = SystemClock.elapsedRealtime()
                val res = s.shoot(dev.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply { addTarget(r.surface) }.build())
                val img = withTimeout(8000) { ch.receive() }
                val ms = SystemClock.elapsedRealtime() - t0
                val bytes = img.bytes(); img.close()
                withContext(Dispatchers.IO) { File(outDir, "jpeg_max_$stamp.jpg").writeBytes(bytes) }
                s.close(); r.close(); prev.close()
                verdict["Max JPEG via app"] = "$size (${mp(size)}MP)"
                "$size (${mp(size)}MP) shutter->file ${ms}ms, ${bytes.size / 1024}KB, exp=${res[CaptureResult.SENSOR_EXPOSURE_TIME]?.div(1e6)}ms ISO=${res[CaptureResult.SENSOR_SENSITIVITY]}"
            }
        }

        // 2. RAW -> DNG
        test("RAW_SENSOR capture -> DNG") {
            if (CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW !in cap) {
                verdict["RAW (DNG) for apps"] = "NO"
                throw Skip("RAW capability not exposed to third-party apps")
            }
            val size = largest(m, ImageFormat.RAW_SENSOR) ?: throw Skip("RAW cap set but no RAW_SENSOR size")
            withCam(back) { dev ->
                val prev = sink(smallYuv(m))
                val (r, ch) = reader(size, ImageFormat.RAW_SENSOR, 2)
                val s = session(dev, listOf(OutputConfiguration(prev.surface), OutputConfiguration(r.surface)))
                warm(dev, s, prev)
                val res = s.shoot(dev.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply { addTarget(r.surface) }.build())
                val img = withTimeout(8000) { ch.receive() }
                val f = File(outDir, "raw_$stamp.dng")
                withContext(Dispatchers.IO) { FileOutputStream(f).use { DngCreator(c, res).writeImage(it, img) } }
                img.close(); s.close(); r.close(); prev.close()
                verdict["RAW (DNG) for apps"] = "YES $size"
                "$size (${mp(size)}MP) -> ${f.name} ${f.length() / 1024}KB"
            }
        }

        // 3. manual exposure honoured?
        test("Manual exposure 1/30s ISO 200 honoured") {
            if (CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR !in cap) {
                verdict["Manual exposure/ISO"] = "NO"
                throw Skip("MANUAL_SENSOR not advertised")
            }
            val er = c[SENSOR_INFO_EXPOSURE_TIME_RANGE]!!; val ir = c[SENSOR_INFO_SENSITIVITY_RANGE]!!
            val exp = 33_333_333L.coerceIn(er.lower, er.upper); val iso = 200.coerceIn(ir.lower, ir.upper)
            val res = manualShot(back, m, exp, iso)
            val aExp = res[CaptureResult.SENSOR_EXPOSURE_TIME] ?: 0L; val aIso = res[CaptureResult.SENSOR_SENSITIVITY] ?: 0
            val ok = abs(aExp - exp) < exp * 0.05 && abs(aIso - iso) <= iso * 0.05
            verdict["Manual exposure/ISO"] = if (ok) "YES" else "IGNORED (asked ${exp / 1e6}ms/$iso, got ${aExp / 1e6}ms/$aIso)"
            if (!ok) throw IllegalStateException("asked ${exp / 1e6}ms ISO$iso, HAL used ${aExp / 1e6}ms ISO$aIso")
            "asked ${exp / 1e6}ms ISO$iso -> got ${aExp / 1e6}ms ISO$aIso"
        }

        // 4. longest exposure
        test("Longest exposure (cap 4s)") {
            if (CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR !in cap) throw Skip("no MANUAL_SENSOR")
            val er = c[SENSOR_INFO_EXPOSURE_TIME_RANGE]!!
            val exp = min(er.upper, 4_000_000_000L)
            val t0 = SystemClock.elapsedRealtime()
            val res = manualShot(back, m, exp, c[SENSOR_INFO_SENSITIVITY_RANGE]!!.lower)
            val got = res[CaptureResult.SENSOR_EXPOSURE_TIME] ?: 0L
            verdict["Longest exposure"] = "${got / 1e6}ms (advertised ${er.upper / 1e6}ms)"
            "asked ${exp / 1e6}ms -> result says ${got / 1e6}ms, wall ${SystemClock.elapsedRealtime() - t0}ms (3 frames)"
        }

        // 5. burst throughput (the number that matters for HDR+/night merging)
        test("YUV burst throughput (2s repeating)") {
            val yuv = m.getOutputSizes(ImageFormat.YUV_420_888).sortedByDescending { area(it) }
            val targets = listOfNotNull(
                yuv.firstOrNull(),
                yuv.minByOrNull { abs(area(it) - 12_000_000L) },
                yuv.minByOrNull { abs(area(it) - 1920L * 1080) }
            ).distinct()
            val lines = mutableListOf<String>()
            for (size in targets) {
                val n = AtomicInteger()
                val fps = withCam(back) { dev ->
                    val r = sink(size, n, 6)
                    val s = session(dev, listOf(OutputConfiguration(r.surface)))
                    s.setRepeatingRequest(dev.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply { addTarget(r.surface) }.build(), null, bg)
                    delay(700); n.set(0); delay(2000)
                    val f = n.get() / 2.0
                    s.stopRepeating(); s.close(); r.close(); f
                }
                lines += "$size (${mp(size)}MP): %.1f fps".format(fps)
            }
            verdict["YUV burst fps"] = lines.joinToString(" | ")
            lines.joinToString(" | ")
        }

        // 6. 108MP via official max-resolution API
        test("Max-resolution pixel mode (Android 12 ULTRA_HIGH_RESOLUTION_SENSOR)") {
            if (Build.VERSION.SDK_INT < 31) throw Skip("needs Android 12+")
            if (CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR !in cap) {
                verdict["108MP max-res API"] = "NOT advertised"
                throw Skip("ULTRA_HIGH_RESOLUTION_SENSOR not advertised — full-res likely only via Xiaomi's own app or highRes JPEG (see test 1)")
            }
            val mm = c[SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION] ?: throw Skip("no max-res stream map")
            val fmt = listOf(ImageFormat.RAW_SENSOR, ImageFormat.JPEG, ImageFormat.YUV_420_888)
                .firstOrNull { (mm.getOutputSizes(it)?.isNotEmpty()) == true } ?: throw Skip("max-res map empty")
            val size = mm.getOutputSizes(fmt).maxByOrNull { area(it) }!!
            withCam(back) { dev ->
                val (r, ch) = reader(size, fmt, 2)
                val oc = OutputConfiguration(r.surface).apply { addSensorPixelModeUsed(CameraMetadata.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION) }
                val s = session(dev, listOf(oc))
                val res = s.shoot(dev.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                    addTarget(r.surface)
                    set(CaptureRequest.SENSOR_PIXEL_MODE, CameraMetadata.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION)
                }.build())
                val img = withTimeout(10_000) { ch.receive() }
                val f = File(outDir, "maxres_$stamp." + if (fmt == ImageFormat.RAW_SENSOR) "dng" else if (fmt == ImageFormat.JPEG) "jpg" else "yuv")
                withContext(Dispatchers.IO) {
                    FileOutputStream(f).use { os ->
                        if (fmt == ImageFormat.RAW_SENSOR) DngCreator(c, res).writeImage(os, img) else os.write(img.bytes())
                    }
                }
                img.close(); s.close(); r.close()
                verdict["108MP max-res API"] = "YES ${fmtName(fmt)} $size"
                "${fmtName(fmt)} $size (${mp(size)}MP) -> ${f.name}"
            }
        }

        // 8. RAW burst throughput — auto AE (light-dependent) and fast manual (sensor-bound)
        test("RAW_SENSOR burst throughput (auto AE, then manual 5ms/ISO400)") {
            if (CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW !in cap) throw Skip("no RAW")
            val size = largest(m, ImageFormat.RAW_SENSOR)!!
            val lines = mutableListOf<String>()
            for (manual in listOf(false, true)) {
                if (manual && CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR !in cap) continue
                val n = AtomicInteger(); val expSum = AtomicLong(); val expN = AtomicInteger()
                val fps = withCam(back) { dev ->
                    val r = ImageReader.newInstance(size.width, size.height, ImageFormat.RAW_SENSOR, 4).apply {
                        setOnImageAvailableListener({ rr ->
                            try { rr.acquireNextImage()?.close(); n.incrementAndGet() } catch (_: Exception) {}
                        }, bg)
                    }
                    val s = session(dev, listOf(OutputConfiguration(r.surface)))
                    val req = dev.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                        addTarget(r.surface)
                        if (manual) {
                            set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
                            set(CaptureRequest.SENSOR_EXPOSURE_TIME, 5_000_000L)
                            set(CaptureRequest.SENSOR_SENSITIVITY, 400)
                            set(CaptureRequest.SENSOR_FRAME_DURATION, 0L) // 0 = as fast as the sensor allows
                        }
                    }.build()
                    s.setRepeatingRequest(req, object : CameraCaptureSession.CaptureCallback() {
                        override fun onCaptureCompleted(ss: CameraCaptureSession, rq: CaptureRequest, res: TotalCaptureResult) {
                            res[CaptureResult.SENSOR_EXPOSURE_TIME]?.let { expSum.addAndGet(it); expN.incrementAndGet() }
                        }
                    }, bg)
                    delay(800); n.set(0); expSum.set(0); expN.set(0); delay(2000)
                    val f = n.get() / 2.0
                    s.stopRepeating(); s.close(); r.close(); f
                }
                val avgExp = if (expN.get() > 0) expSum.get().toDouble() / expN.get() / 1e6 else 0.0
                lines += "${if (manual) "manual 5ms ISO400" else "auto AE"}: %.1f fps (avg exp %.1fms)".format(fps, avgExp)
            }
            verdict["RAW burst fps"] = lines.joinToString(" | ")
            lines.joinToString(" | ")
        }

        // 9. Save a real RAW burst for desktop pipeline development
        test("Save 8-frame RAW burst as DNG (input for the Rust merge pipeline)", 90_000) {
            if (CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW !in cap) throw Skip("no RAW")
            val size = largest(m, ImageFormat.RAW_SENSOR)!!
            val dir = File(outDir, "burst_$stamp").apply { mkdirs() }
            withCam(back) { dev ->
                val (r, ch) = reader(size, ImageFormat.RAW_SENSOR, 4)
                val results = ConcurrentHashMap<Long, TotalCaptureResult>()
                val s = session(dev, listOf(OutputConfiguration(r.surface)))
                s.setRepeatingRequest(dev.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply { addTarget(r.surface) }.build(),
                    object : CameraCaptureSession.CaptureCallback() {
                        override fun onCaptureCompleted(ss: CameraCaptureSession, rq: CaptureRequest, res: TotalCaptureResult) {
                            res[CaptureResult.SENSOR_TIMESTAMP]?.let { results[it] = res }
                        }
                    }, bg)
                delay(1200) // let AE/AWB settle
                while (true) { val old = ch.tryReceive().getOrNull() ?: break; old.close() }
                var saved = 0; var total = 0L; val t0 = SystemClock.elapsedRealtime()
                while (saved < 8) {
                    val img = withTimeout(5000) { ch.receive() }
                    var res: TotalCaptureResult? = null
                    repeat(50) { if (res == null) { res = results[img.timestamp]; if (res == null) delay(20) } }
                    val meta = res
                    if (meta == null) { img.close(); continue }
                    val f = File(dir, "frame_%02d.dng".format(saved))
                    withContext(Dispatchers.IO) { FileOutputStream(f).use { DngCreator(c, meta).writeImage(it, img) } }
                    img.close(); total += f.length(); saved++
                }
                val ms = SystemClock.elapsedRealtime() - t0
                s.stopRepeating(); s.close(); r.close()
                verdict["RAW burst saved"] = "${dir.name}/ (8 x $size)"
                "8 x $size -> ${dir.name}/ (${total / 1024 / 1024}MB, ${ms}ms incl. DNG writing)"
            }
        }

        // 10. 30s exposure: driver says 30s, Android API says 16s
        test("30-second exposure (beyond the advertised Android limit)", 80_000) {
            if (CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR !in cap) throw Skip("no MANUAL_SENSOR")
            val asked = 30_000_000_000L
            val t0 = SystemClock.elapsedRealtime()
            val res = withCam(back) { dev ->
                val r = sink(smallYuv(m))
                val s = session(dev, listOf(OutputConfiguration(r.surface)))
                val x = s.shoot(dev.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                    addTarget(r.surface)
                    set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
                    set(CaptureRequest.SENSOR_EXPOSURE_TIME, asked)
                    set(CaptureRequest.SENSOR_SENSITIVITY, c[SENSOR_INFO_SENSITIVITY_RANGE]!!.lower)
                    set(CaptureRequest.SENSOR_FRAME_DURATION, asked)
                }.build())
                s.close(); r.close(); x
            }
            val wall = SystemClock.elapsedRealtime() - t0
            val got = res[CaptureResult.SENSOR_EXPOSURE_TIME] ?: 0L
            verdict["30s exposure"] = "${got / 1e6}ms reported, ${wall}ms wall"
            "asked 30000ms -> result says ${got / 1e6}ms, wall ${wall}ms (wall >> 16s means the sensor really exposed longer)"
        }

        // 11. 108MP attempt via MediaTek remosaic vendor tag
        test("108MP attempt: 12000x9000 surface + com.mediatek remosaicenable", 60_000) {
            val tag = "com.mediatek.control.capture.remosaicenable"
            if (c.availableCaptureRequestKeys.none { it.name == tag }) throw Skip("$tag not exposed to apps")
            val notes = mutableListOf<String>()
            val full = Size(12000, 9000)
            // A: ask the framework for a 12000x9000 output directly
            for (fmt in listOf(ImageFormat.JPEG, ImageFormat.YUV_420_888)) {
                try {
                    withCam(back) { dev ->
                        val (r, ch) = reader(full, fmt, 1)
                        try {
                            val params = dev.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply { setVendorFlag(tag, true) }.build()
                            val s = session(dev, listOf(OutputConfiguration(r.surface)), params)
                            s.shoot(dev.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                                addTarget(r.surface); setVendorFlag(tag, true)
                            }.build())
                            val img = withTimeout(20_000) { ch.receive() }
                            val f = File(outDir, "full108_$stamp." + if (fmt == ImageFormat.JPEG) "jpg" else "yuv")
                            val bytes = img.bytes()
                            withContext(Dispatchers.IO) { f.writeBytes(bytes) }
                            notes += "${fmtName(fmt)} 12000x9000: GOT ${img.width}x${img.height} -> ${f.name}"
                            img.close(); s.close()
                        } finally { r.close() }
                    }
                } catch (e: Throwable) {
                    notes += "${fmtName(fmt)} 12000x9000: refused — ${e.javaClass.simpleName}: ${e.message?.take(140)}"
                }
            }
            // B: normal 4000x3000 RAW with remosaic on — does the HAL acknowledge it / change the frame?
            try {
                val size = largest(m, ImageFormat.RAW_SENSOR) ?: throw Skip("no RAW")
                withCam(back) { dev ->
                    val (r, ch) = reader(size, ImageFormat.RAW_SENSOR, 2)
                    var type = "?"
                    val params = dev.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply { type = setVendorFlag(tag, true) }.build()
                    val s = session(dev, listOf(OutputConfiguration(r.surface)), params)
                    val res = s.shoot(dev.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                        addTarget(r.surface); setVendorFlag(tag, true)
                    }.build())
                    val img = withTimeout(10_000) { ch.receive() }
                    val f = File(outDir, "raw_remosaic_$stamp.dng")
                    withContext(Dispatchers.IO) { FileOutputStream(f).use { DngCreator(c, res).writeImage(it, img) } }
                    notes += "RAW $size remosaic=1 (tag type $type): frame ${img.width}x${img.height}, result tag=${res.vendorValue(tag)} -> ${f.name} (compare sharpness with raw_$stamp.dng)"
                    img.close(); s.close(); r.close()
                }
            } catch (e: Throwable) {
                notes += "RAW remosaic: ${e.javaClass.simpleName}: ${e.message?.take(140)}"
            }
            verdict["108MP via remosaic"] = if (notes.any { "GOT" in it }) "YES — see test 11" else "NO (public API refuses 12000x9000)"
            notes.joinToString("\n        ")
        }

        // 12. Face test: one long exposure (what Xiaomi did indoors) vs a burst of short ones, same brightness
        test("Face test: 1 x 70ms vs 12 x 12ms RAW (point at a face, hold normally)", 120_000) {
            if (CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR !in cap ||
                CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW !in cap) throw Skip("needs MANUAL_SENSOR and RAW")
            val size = largest(m, ImageFormat.RAW_SENSOR)!!
            val dir = File(outDir, "facetest_$stamp").apply { mkdirs() }
            val isoRange = c[SENSOR_INFO_SENSITIVITY_RANGE]!!
            val fdModes = c[STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES]?.toList() ?: emptyList()
            val fdMode = if (CameraMetadata.STATISTICS_FACE_DETECT_MODE_SIMPLE in fdModes)
                CameraMetadata.STATISTICS_FACE_DETECT_MODE_SIMPLE else CameraMetadata.STATISTICS_FACE_DETECT_MODE_OFF
            withCam(back) { dev ->
                val (r, ch) = reader(size, ImageFormat.RAW_SENSOR, 6)
                val results = ConcurrentHashMap<Long, TotalCaptureResult>()
                val cb = object : CameraCaptureSession.CaptureCallback() {
                    override fun onCaptureCompleted(ss: CameraCaptureSession, rq: CaptureRequest, res: TotalCaptureResult) {
                        res[CaptureResult.SENSOR_TIMESTAMP]?.let { results[it] = res }
                    }
                }
                val s = session(dev, listOf(OutputConfiguration(r.surface)))

                // 1. let auto-exposure meter the scene, as Xiaomi's camera would
                s.setRepeatingRequest(dev.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                    addTarget(r.surface); set(CaptureRequest.STATISTICS_FACE_DETECT_MODE, fdMode)
                }.build(), cb, bg)
                delay(1500)
                s.stopRepeating()
                delay(300)
                while (true) { val old = ch.tryReceive().getOrNull() ?: break; old.close() }
                val metered = results.values.maxByOrNull { it[CaptureResult.SENSOR_TIMESTAMP] ?: 0L }
                    ?: throw IllegalStateException("no metering result")
                val faces = metered[CaptureResult.STATISTICS_FACES]?.size ?: 0
                val autoExp = metered[CaptureResult.SENSOR_EXPOSURE_TIME] ?: 33_000_000L
                val autoIso = metered[CaptureResult.SENSOR_SENSITIVITY] ?: 400
                val light = autoExp.toDouble() * autoIso // keep exposure x gain constant = same brightness
                results.clear()

                fun req(exp: Long): CaptureRequest = dev.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                    addTarget(r.surface)
                    set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
                    set(CaptureRequest.SENSOR_EXPOSURE_TIME, exp)
                    set(CaptureRequest.SENSOR_SENSITIVITY, (light / exp).toInt().coerceIn(isoRange.lower, isoRange.upper))
                    set(CaptureRequest.SENSOR_FRAME_DURATION, exp)
                    set(CaptureRequest.STATISTICS_FACE_DETECT_MODE, fdMode)
                }.build()

                suspend fun saveNext(name: String): TotalCaptureResult {
                    val img = withTimeout(10_000) { ch.receive() }
                    var res: TotalCaptureResult? = null
                    repeat(100) { if (res == null) { res = results[img.timestamp]; if (res == null) delay(20) } }
                    val meta = res ?: run { img.close(); throw IllegalStateException("no metadata for $name") }
                    withContext(Dispatchers.IO) { FileOutputStream(File(dir, name)).use { DngCreator(c, meta).writeImage(it, img) } }
                    img.close()
                    return meta
                }

                // A: one 70 ms frame (like the stock camera's indoor shot)
                s.capture(req(70_000_000L), cb, bg)
                val a = saveNext("A_single_70ms.dng")

                // B: 12 short frames, merged later by our pipeline
                s.captureBurst(List(12) { req(12_000_000L) }, cb, bg)
                val b = (0 until 12).map { saveNext("B_burst_%02d_12ms.dng".format(it)) }
                s.close(); r.close()

                val ts = b.mapNotNull { it[CaptureResult.SENSOR_TIMESTAMP] }
                val spanMs = if (ts.size > 1) (ts.max() - ts.min()) / 1e6 else 0.0
                val fmt = { x: TotalCaptureResult -> "${(x[CaptureResult.SENSOR_EXPOSURE_TIME] ?: 0L) / 1e6}ms ISO ${x[CaptureResult.SENSOR_SENSITIVITY]}" }
                verdict["Face test"] = "A ${fmt(a)} | B 12 x ${fmt(b.first())}, burst span %.0f ms | faces seen: $faces".format(spanMs)
                "auto-exposure chose ${autoExp / 1e6}ms ISO $autoIso; faces detected: $faces\n" +
                    "        A = 1 frame ${fmt(a)}\n" +
                    "        B = 12 frames ${fmt(b.first())}, whole burst took %.0f ms\n".format(spanMs) +
                    "        files: ${dir.name}/ (open A and B_burst_00 side by side; B frames get merged by the pipeline)"
            }
        }

        gpuTest()

        // 7. can we actually open every lens?
        val ids = withContext(Dispatchers.Default) { discoverIds() }
        val lensResults = mutableListOf<String>()
        for (id in (ids.listed + ids.hidden)) {
            test("Open + capture camera id=$id ${if (id in ids.hidden) "[HIDDEN]" else ""}") {
                val cc = chars(id); val mm = cc[SCALER_STREAM_CONFIGURATION_MAP]!!
                withTimeout(8000) {
                    withCam(id) { dev ->
                        val (r, ch) = reader(smallYuv(mm), ImageFormat.YUV_420_888, 3)
                        val s = session(dev, listOf(OutputConfiguration(r.surface)))
                        s.shoot(dev.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply { addTarget(r.surface) }.build())
                        withTimeout(4000) { ch.receive() }.close()
                        s.close(); r.close()
                    }
                }
                lensResults += "$id:OK"
                "frame received (${cc[SENSOR_INFO_PIXEL_ARRAY_SIZE]}, focal ${cc[LENS_INFO_AVAILABLE_FOCAL_LENGTHS]?.joinToString()}mm)"
            }
            if (lensResults.none { it.startsWith("$id:") }) lensResults += "$id:FAIL"
        }
        // physical lenses behind a logical camera
        for (logical in (ids.listed + ids.hidden)) {
            val lc = chars(logical)
            for (pid in lc.physicalCameraIds) {
                test("Physical lens $pid via logical $logical") {
                    val pm = chars(pid)[SCALER_STREAM_CONFIGURATION_MAP] ?: throw Skip("no stream map for $pid")
                    withCam(logical) { dev ->
                        val (r, ch) = reader(smallYuv(pm), ImageFormat.YUV_420_888, 3)
                        val oc = OutputConfiguration(r.surface).apply { setPhysicalCameraId(pid) }
                        val s = session(dev, listOf(oc))
                        s.shoot(dev.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply { addTarget(r.surface) }.build())
                        withTimeout(4000) { ch.receive() }.close()
                        s.close(); r.close()
                    }
                    lensResults += "$pid(phys):OK"
                    "frame received from physical $pid"
                }
            }
        }
        verdict["Lens access"] = lensResults.joinToString(" ")

        log("\n################ VERDICT ################")
        verdict.forEach { (k, v) -> log("%-26s %s".format(k, v)) }
    }

    private suspend fun gpuTest() {
        // 13. GPU: declared Vulkan support + a real merge-style compute workload (GLES 3.1), checked against the CPU
        test("GPU: Vulkan support + compute merge benchmark (12 frames x 12 MP)", 180_000) {
            val feats = packageManager.systemAvailableFeatures
            fun feat(name: String) = feats.firstOrNull { it.name == name }?.version
            val vkVer = feat(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION)
            val vkStr = vkVer?.let { "${it ushr 22}.${(it ushr 12) and 0x3FF}.${it and 0xFFF}" } ?: "none"
            val vkLevel = feat(PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL)
            val vkCompute = feat(PackageManager.FEATURE_VULKAN_HARDWARE_COMPUTE)
            val deqp = feat(PackageManager.FEATURE_VULKAN_DEQP_LEVEL)
                ?.let { "${it ushr 9}-%02d-%02d".format((it ushr 5) and 0xF, it and 0x1F) } ?: "not declared"
            val glEs = getSystemService(android.app.ActivityManager::class.java).deviceConfigurationInfo.glEsVersion
            log("  Vulkan $vkStr, level=$vkLevel, compute=$vkCompute, driver conformance (dEQP) date=$deqp, GLES $glEs")

            val single = java.util.concurrent.Executors.newSingleThreadExecutor()
            val r = try {
                withContext(single.asCoroutineDispatcher()) { GlComputeBench.run(4000 * 3000, 12) }
            } finally { single.shutdown() }
            verdict["GPU"] = "Vulkan $vkStr (dEQP $deqp) | merge 12x12MP: GPU %.0f ms vs CPU 1-thread %.0f ms | ${r.note}".format(r.gpuMs, r.cpuMs)
            "${r.renderer} / ${r.glVersion}\n" +
                "        upload %.0f ms | GPU %.0f ms | CPU single-thread %.0f ms | speed-up x%.1f\n".format(r.uploadMs, r.gpuMs, r.cpuMs, r.cpuMs / r.gpuMs) +
                "        correctness: max relative error %.2e -> ${r.note}".format(r.maxRelError)
        }
    }

    private suspend fun manualShot(id: String, m: StreamConfigurationMap, exp: Long, iso: Int): TotalCaptureResult =
        withCam(id) { dev ->
            val r = sink(smallYuv(m))
            val s = session(dev, listOf(OutputConfiguration(r.surface)))
            val req = dev.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                addTarget(r.surface)
                set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)
                set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
                set(CaptureRequest.SENSOR_EXPOSURE_TIME, exp)
                set(CaptureRequest.SENSOR_SENSITIVITY, iso)
                set(CaptureRequest.SENSOR_FRAME_DURATION, exp)
            }.build()
            var last: TotalCaptureResult? = null
            repeat(3) { last = s.shoot(req) } // settle pipeline
            s.close(); r.close()
            last!!
        }
}
