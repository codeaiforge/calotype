// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.gl

import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

private const val TAG = "CalotypeViewfinder"

/** Which overlays the shader draws. */
data class OverlayFlags(val grid: Boolean, val level: Boolean, val zebra: Boolean, val peaking: Boolean) {
    internal fun bits() = (if (grid) 1 else 0) or (if (level) 2 else 0) or (if (zebra) 4 else 0) or (if (peaking) 8 else 0)
}

/**
 * Draws the camera preview (an external OES texture) and every overlay in one fragment shader
 * pass (ADR-0006). Compose never sees pixels: it only hosts the GLSurfaceView.
 *
 * GPU time per frame is measured with EXT_disjoint_timer_query when the driver has it and
 * logged every 120 frames, so overlay cost can be compared with overlays on and off.
 */
internal class ViewfinderRenderer(
    private val onSurfaceTexture: (SurfaceTexture) -> Unit,
    private val onFirstFrame: () -> Unit,
    private val requestRender: () -> Unit
) : GLSurfaceView.Renderer {
    @Volatile var overlays = OverlayFlags(grid = true, level = true, zebra = false, peaking = false)

    /** Device roll in radians (positive = right edge down). */
    @Volatile var roll = 0f

    /** Width / height of the camera image after the texture transform (portrait 4:3 = 0.75). */
    @Volatile var contentAspect = 0.75f

    /** Pixels per dp, for overlay line widths. */
    @Volatile var density = 1f

    /**
     * Centre crop of the camera image, 1 = whole image (#71, ADR-0025): the view shows the centre
     * 1/zoom of the frame, the same window the core keeps for the photo. Overlays stay in view
     * coordinates.
     */
    @Volatile var zoom = 1f

    private val main = Handler(Looper.getMainLooper())
    private var program = 0
    private var texture = 0
    private var surfaceTexture: SurfaceTexture? = null
    private val texMatrix = FloatArray(16)
    private var viewW = 1
    private var viewH = 1
    private var firstFrameSent = false
    private val timer = GpuTimer()

    private val quad =
        ByteBuffer
            .allocateDirect(8 * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)).position(0) }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        program = Shaders.link(Shaders.VERTEX, Shaders.FRAGMENT)
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        texture = ids[0]
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        firstFrameSent = false
        Log.i(
            "CalotypeCamera",
            "startup: GL surface created at +${android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime()} ms"
        )
        timer.init()
        val st = SurfaceTexture(texture).apply { setOnFrameAvailableListener { requestRender() } }
        surfaceTexture = st
        main.post { onSurfaceTexture(st) }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewW = width
        viewH = height
        GLES30.glViewport(0, 0, width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        val st = surfaceTexture ?: return
        st.updateTexImage()
        st.getTransformMatrix(texMatrix)
        drawPass(overlays.bits())
        // Overlay cost: on sampled frames, redraw the same texture after draining the GPU, so the
        // timing holds the shader only, not the wait for the camera buffer.
        timer.measure(overlays.bits()) { flags -> drawPass(flags) }
        // GLSurfaceView also draws once before the camera delivers anything; only a texture
        // with a camera timestamp counts as the first live frame.
        if (!firstFrameSent && st.timestamp != 0L) {
            firstFrameSent = true
            val sinceStart = android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime()
            Log.i("CalotypeCamera", "startup: first camera frame drawn at +$sinceStart ms")
            main.post(onFirstFrame)
        }
    }

    private fun drawPass(flags: Int) {
        GLES30.glUseProgram(program)
        // Centre-crop the camera image to fill the view.
        val viewAspect = viewW.toFloat() / viewH
        val (sx, sy) = if (viewAspect > contentAspect) 1f to contentAspect / viewAspect else viewAspect / contentAspect to 1f
        val z = zoom.coerceAtLeast(1f)
        GLES30.glUniform2f(GLES30.glGetUniformLocation(program, "uCrop"), sx / z, sy / z)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(program, "uTexMatrix"), 1, false, texMatrix, 0)
        GLES30.glUniform2f(GLES30.glGetUniformLocation(program, "uViewPx"), viewW.toFloat(), viewH.toFloat())
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uDp"), density)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "uFlags"), flags)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uRoll"), roll)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "uTex"), 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
        val pos = GLES30.glGetAttribLocation(program, "aPos")
        GLES30.glEnableVertexAttribArray(pos)
        GLES30.glVertexAttribPointer(pos, 2, GLES30.GL_FLOAT, false, 0, quad)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
    }

    /** Called from the GL thread when the view pauses: the texture dies with the context. */
    fun onPause() {
        surfaceTexture?.release()
        surfaceTexture = null
    }
}

/**
 * Overlay cost, robust to the GPU changing its clock. Only when measuring (see [enabled]): every
 * 30th frame, after draining the GPU,
 * time the pass without overlays and then with the current ones, back to back on the same
 * texture. Averages of 10 samples are logged. Measurement only (glFinish stalls); the other 29
 * frames run freely. Used instead of timer queries, which the Redmi's GPU lacks.
 */
private const val SAMPLE_EVERY_FRAMES = 30
private const val SAMPLES_PER_LOG = 10
private const val NS_PER_MS = 1e6
private val NAMES = arrayOf("grid", "level", "zebra", "peaking", "all four")

private class GpuTimer {
    private var frameNo = 0
    private var baseNs = 0L
    private var withNs = 0L
    private var samples = 0

    /** Off unless `adb shell setprop log.tag.CalotypeViewfinder DEBUG`: it stalls the GPU. */
    private var enabled = false

    fun init() {
        enabled = Log.isLoggable(TAG, Log.DEBUG)
        frameNo = 0
        baseNs = 0
        withNs = 0
        samples = 0
    }

    private fun time(pass: () -> Unit): Long {
        GLES30.glFinish()
        val start = System.nanoTime()
        pass()
        GLES30.glFinish()
        return System.nanoTime() - start
    }

    private val single = intArrayOf(1, 2, 4, 8, 15)
    private val singleNs = LongArray(5)

    fun measure(flags: Int, pass: (Int) -> Unit) {
        if (!enabled || ++frameNo % SAMPLE_EVERY_FRAMES != 0) return
        baseNs += time { pass(0) }
        withNs += time { pass(flags) }
        single.forEachIndexed { i, f -> singleNs[i] += time { pass(f) } }
        if (++samples == SAMPLES_PER_LOG) {
            val base = baseNs / samples / NS_PER_MS
            val with = withNs / samples / NS_PER_MS
            val each = single.indices.joinToString { i -> "%s %.2f".format(NAMES[i], singleNs[i] / samples / NS_PER_MS - base) }
            Log.i(TAG, "viewfinder pass: %.3f ms bare, overlay cost %.3f ms (flags %d); alone: %s".format(base, with - base, flags, each))
            baseNs = 0
            withNs = 0
            singleNs.fill(0)
            samples = 0
        }
        pass(flags) // leave this frame's own image on screen
    }
}
