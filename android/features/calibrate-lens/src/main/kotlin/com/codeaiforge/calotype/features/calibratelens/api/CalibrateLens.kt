// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.features.calibratelens.api

import android.content.Context
import android.os.Build
import android.util.Log
import com.codeaiforge.calotype.entities.lens.api.LensCalibration
import com.codeaiforge.calotype.entities.lens.api.LensCalibrations
import com.codeaiforge.calotype.shared.camera.CameraController
import com.codeaiforge.calotype.shared.nativebridge.CalotypeCore
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import uniffi.calotype_ffi.BoardCorners
import uniffi.calotype_ffi.fitLens

private const val TAG = "CalotypeCalibrate"

/** Inner corners per board row (calotype-calib `BOARD_COLS`). */
private const val BOARD_COLS = 9
private const val FULL_TURN = 360
private const val QUARTER_TURN = 90
private const val HALF_TURN = 180
private const val THREE_QUARTER_TURN = 270

/** The view is split 3 × 3; every area needs a board, corners first in importance. */
const val AREAS = 9
private const val GRID = 3

/** Shots kept per area: enough corners for the fit, few enough to finish quickly. */
private const val SHOTS_PER_AREA = 3

/** How often the live view is sampled, and how far the board must move to count again. */
private const val SAMPLE_MS = 400L
private const val MIN_MOVE = 0.04f

/** A point in the upright view, 0..1 on both axes. */
data class ViewPoint(val x: Float, val y: Float)

/**
 * Where calibration stands: shots per area (row by row, upright), the board's outline in the last
 * frame (null when none was found), and, once every area has a shot, the result to accept.
 */
data class CalibrationState(
    val shotsPerArea: List<Int> = List(AREAS) { 0 },
    val board: List<ViewPoint>? = null,
    val result: LensCalibration? = null
) {
    val areasDone: Int get() = shotsPerArea.count { it > 0 }
    val shots: Int get() = shotsPerArea.sum()
}

/**
 * Calibrates a camera's distortion (#36, Figma screen 13): samples the live RAW stream, finds the
 * checkerboard (calotype-calib), keeps boards spread over the 3 × 3 areas, then fits the lens
 * profile once every area has one. Progress is saved per camera, so "Keep for later" survives
 * leaving the screen. Offline; frames are never stored, only the corners found in them.
 */
class CalibrateLens(context: Context, private val camera: CameraController, private val cameraId: String) {
    private val calibrations = LensCalibrations.of(context.filesDir)
    private val pending = File(File(context.filesDir, "lens"), "pending-$cameraId.json")
    private val views = mutableListOf<BoardCorners>()
    private val mutableState = MutableStateFlow(CalibrationState())
    val state: StateFlow<CalibrationState> = mutableState.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private var sampling: Job? = null

    init {
        scope.launch { restore() }
    }

    /** Samples the live view until every area has a board, then fits. */
    fun start() {
        if (sampling?.isActive == true) return
        sampling =
            scope.launch {
                while (isActive && mutableState.value.areasDone < AREAS) {
                    delay(SAMPLE_MS)
                    sample()
                }
                if (isActive) finish()
            }
    }

    fun stop() {
        sampling?.cancel()
    }

    /** "Keep for later": progress stays on disk for the next time. */
    fun keepForLater() {
        stop()
        scope.launch { save() }
    }

    /** "Discard" or "Try again": forget every shot. */
    fun discard() {
        stop()
        scope.launch {
            views.clear()
            pending.delete()
            mutableState.value = CalibrationState()
        }
    }

    /** "Use calibration": photos from this camera are straightened from now on. */
    fun accept() {
        val result = mutableState.value.result ?: return
        calibrations.save(cameraId, result)
        pending.delete()
    }

    private fun sample() {
        val taken = camera.takeNewest() ?: return
        val board =
            try {
                CalotypeCore.ingest(taken, "${Build.MANUFACTURER} ${Build.MODEL}").use { it.findBoard() }
            } catch (
                // A frame that fails to copy is skipped; the next one comes in 0.4 s.
                @Suppress("TooGenericExceptionCaught") e: Exception
            ) {
                Log.w(TAG, "frame skipped", e)
                null
            } finally {
                taken.close()
            }
        val upright = board?.let { outline(it, camera.sensorOrientation) }
        mutableState.update { it.copy(board = upright) }
        if (board == null || upright == null) return
        val areas = areasOf(upright)
        val last = views.lastOrNull()?.let { outline(it, camera.sensorOrientation) }
        val moved =
            last == null || centre(last).let { c -> centre(upright).let { n -> kotlin.math.hypot(n.x - c.x, n.y - c.y) } } > MIN_MOVE
        if (areas.any { mutableState.value.shotsPerArea[it] < SHOTS_PER_AREA } && moved) {
            views += board
            mutableState.update { s -> s.copy(shotsPerArea = s.shotsPerArea.mapIndexed { i, n -> if (i in areas) n + 1 else n }) }
            save()
        }
    }

    private fun finish() {
        val fit = fitLens(views) ?: return
        Log.i(TAG, "fit: k1 ${fit.k1}, k2 ${fit.k2}, bend ${fit.bendBefore} → ${fit.bendAfter} from ${views.size} boards")
        mutableState.update { it.copy(result = LensCalibration(fit.k1, fit.k2, fit.bendBefore, fit.bendAfter, System.currentTimeMillis())) }
    }

    private fun save() {
        pending.parentFile?.mkdirs()
        val list = JSONArray()
        for (b in views) {
            list.put(
                JSONObject().put(
                    "width",
                    b.width.toLong()
                ).put("height", b.height.toLong()).put("points", JSONArray(b.points.map(Float::toDouble)))
            )
        }
        pending.writeText(list.toString())
    }

    private fun restore() {
        val list = runCatching { JSONArray(pending.readText()) }.getOrNull() ?: return
        for (i in 0 until list.length()) {
            val o = list.getJSONObject(i)
            val pts = o.getJSONArray("points")
            views +=
                BoardCorners(
                    o.getLong("width").toUInt(),
                    o.getLong("height").toUInt(),
                    List(pts.length()) {
                        pts.getDouble(it).toFloat()
                    }
                )
        }
        val shots = MutableList(AREAS) { 0 }
        views.forEach { b -> outline(b, camera.sensorOrientation)?.let(::areasOf)?.forEach { shots[it]++ } }
        mutableState.value = CalibrationState(shotsPerArea = shots)
    }

    companion object {
        /** The board's four outer corners, upright (0..1), from its corners in sensor orientation. */
        fun outline(b: BoardCorners, sensorOrientation: Int): List<ViewPoint>? {
            val cols = BOARD_COLS
            val n = b.points.size / 2
            if (n < cols) return null
            val corner = { i: Int ->
                upright(b.points[2 * i] / b.width.toFloat(), b.points[2 * i + 1] / b.height.toFloat(), sensorOrientation)
            }
            return listOf(corner(0), corner(cols - 1), corner(n - 1), corner(n - cols))
        }

        /** Sensor → upright, for a clockwise turn of [degrees] (as the develop's `orient`). */
        fun upright(u: Float, v: Float, degrees: Int): ViewPoint = when (degrees % FULL_TURN) {
            QUARTER_TURN -> ViewPoint(1 - v, u)
            HALF_TURN -> ViewPoint(1 - u, 1 - v)
            THREE_QUARTER_TURN -> ViewPoint(v, 1 - u)
            else -> ViewPoint(u, v)
        }

        fun centre(outline: List<ViewPoint>) = ViewPoint(outline.map { it.x }.average().toFloat(), outline.map { it.y }.average().toFloat())

        /** The 3 × 3 area, row by row, that holds [p]. */
        fun areaOf(p: ViewPoint): Int {
            val col = (p.x * GRID).toInt().coerceIn(0, GRID - 1)
            val row = (p.y * GRID).toInt().coerceIn(0, GRID - 1)
            return row * GRID + col
        }

        /** The areas the board reaches: those holding its centre or one of its outer corners. */
        fun areasOf(outline: List<ViewPoint>): Set<Int> = (outline + centre(outline)).map(::areaOf).toSet()
    }
}
