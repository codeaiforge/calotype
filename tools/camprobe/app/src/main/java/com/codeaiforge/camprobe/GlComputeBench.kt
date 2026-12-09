// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.camprobe

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.opengl.GLES31
import android.os.SystemClock
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * Merge-style GPU workload on OpenGL ES 3.1 compute (a stand-in until the Rust/wgpu core exists).
 *
 * Per frame and per 16-bit sample: robustness weight w = 1 / (1 + k*(v - ref)^2), acc += w * v.
 * That is the inner loop of an HDR+-style merge (without alignment). We run it `frames` times over
 * `pixels` samples, time GPU vs single-thread CPU, and verify the first 2048 GPU results against the CPU.
 * Must run on ONE thread (EGL contexts are thread-bound).
 */
object GlComputeBench {

    data class Result(
        val renderer: String, val glVersion: String,
        val gpuMs: Double, val cpuMs: Double, val uploadMs: Double,
        val maxRelError: Double, val note: String
    )

    private const val SHADER = """#version 310 es
layout(local_size_x = 256) in;
layout(std430, binding = 0) readonly buffer In  { uint px[]; };
layout(std430, binding = 1) readonly buffer Ref { uint rf[]; };
layout(std430, binding = 2) buffer Acc { vec2 acc[]; };
uniform uint n;
void main() {
    uint i = gl_GlobalInvocationID.x;
    if (i >= n) return;
    uint a = px[i];
    uint r = rf[i];
    vec2 v  = vec2(float(a & 0xFFFFu), float(a >> 16u));
    vec2 rv = vec2(float(r & 0xFFFFu), float(r >> 16u));
    vec2 d  = (v - rv) / 1023.0;
    vec2 w  = 1.0 / (1.0 + 400.0 * d * d);
    acc[i] += w * v;
}
"""

    private fun sample(i: Int, salt: Int): Int = ((i * 2654435761L.toInt() + salt) ushr 7) and 0x3FF // 10-bit like RAW

    fun run(pixels: Int, frames: Int): Result {
        val pairs = pixels / 2
        val dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(EGL14.eglInitialize(dpy, IntArray(1), 0, IntArray(1), 0)) { "eglInitialize failed" }
        val cfgs = arrayOfNulls<EGLConfig>(1)
        val num = IntArray(1)
        EGL14.eglChooseConfig(dpy, intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE), 0, cfgs, 0, 1, num, 0)
        check(num[0] > 0) { "no ES3 EGL config" }
        val ctx = EGL14.eglCreateContext(dpy, cfgs[0], EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
        val surf = EGL14.eglCreatePbufferSurface(dpy, cfgs[0], intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        check(EGL14.eglMakeCurrent(dpy, surf, surf, ctx)) { "eglMakeCurrent failed" }

        val bufs = IntArray(3)
        var prog = 0
        try {
            val renderer = GLES31.glGetString(GLES31.GL_RENDERER) ?: "?"
            val version = GLES31.glGetString(GLES31.GL_VERSION) ?: "?"

            // compile
            val sh = GLES31.glCreateShader(GLES31.GL_COMPUTE_SHADER)
            GLES31.glShaderSource(sh, SHADER)
            GLES31.glCompileShader(sh)
            val st = IntArray(1)
            GLES31.glGetShaderiv(sh, GLES31.GL_COMPILE_STATUS, st, 0)
            check(st[0] != 0) { "compute shader compile failed: " + GLES31.glGetShaderInfoLog(sh) }
            prog = GLES31.glCreateProgram()
            GLES31.glAttachShader(prog, sh)
            GLES31.glLinkProgram(prog)
            GLES31.glGetProgramiv(prog, GLES31.GL_LINK_STATUS, st, 0)
            check(st[0] != 0) { "link failed: " + GLES31.glGetProgramInfoLog(prog) }
            GLES31.glDeleteShader(sh)

            // data: frame and reference as packed 2 x uint16 per uint
            val tUp = SystemClock.elapsedRealtimeNanos()
            val inBuf = ByteBuffer.allocateDirect(pairs * 4).order(ByteOrder.nativeOrder())
            val refBuf = ByteBuffer.allocateDirect(pairs * 4).order(ByteOrder.nativeOrder())
            val inI = inBuf.asIntBuffer(); val refI = refBuf.asIntBuffer()
            for (i in 0 until pairs) {
                inI.put(i, sample(2 * i, 1) or (sample(2 * i + 1, 1) shl 16))
                refI.put(i, sample(2 * i, 9) or (sample(2 * i + 1, 9) shl 16))
            }
            GLES31.glGenBuffers(3, bufs, 0)
            GLES31.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, bufs[0])
            GLES31.glBufferData(GLES31.GL_SHADER_STORAGE_BUFFER, pairs * 4, inBuf, GLES31.GL_STATIC_DRAW)
            GLES31.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, bufs[1])
            GLES31.glBufferData(GLES31.GL_SHADER_STORAGE_BUFFER, pairs * 4, refBuf, GLES31.GL_STATIC_DRAW)
            GLES31.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, bufs[2])
            GLES31.glBufferData(GLES31.GL_SHADER_STORAGE_BUFFER, pairs * 8, null, GLES31.GL_DYNAMIC_COPY)
            val zero = ByteBuffer.allocateDirect(pairs * 8).order(ByteOrder.nativeOrder())
            GLES31.glBufferSubData(GLES31.GL_SHADER_STORAGE_BUFFER, 0, pairs * 8, zero)
            for (b in 0 until 3) GLES31.glBindBufferBase(GLES31.GL_SHADER_STORAGE_BUFFER, b, bufs[b])
            GLES31.glFinish()
            val uploadMs = (SystemClock.elapsedRealtimeNanos() - tUp) / 1e6

            GLES31.glUseProgram(prog)
            GLES31.glUniform1ui(GLES31.glGetUniformLocation(prog, "n"), pairs)
            val groups = (pairs + 255) / 256
            check(groups <= 65535) { "too many work groups: $groups" }

            // GPU timing: frames dispatches, then wait
            val t0 = SystemClock.elapsedRealtimeNanos()
            repeat(frames) {
                GLES31.glDispatchCompute(groups, 1, 1)
                GLES31.glMemoryBarrier(GLES31.GL_SHADER_STORAGE_BARRIER_BIT)
            }
            GLES31.glFinish()
            val gpuMs = (SystemClock.elapsedRealtimeNanos() - t0) / 1e6
            val err = GLES31.glGetError()
            check(err == GLES31.GL_NO_ERROR) { "GL error 0x" + Integer.toHexString(err) }

            // read back first 2048 results (1024 pairs)
            val checkPairs = minOf(1024, pairs)
            GLES31.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, bufs[2])
            val mapped = GLES31.glMapBufferRange(GLES31.GL_SHADER_STORAGE_BUFFER, 0, checkPairs * 8, GLES31.GL_MAP_READ_BIT) as ByteBuffer
            val gpuVals = mapped.order(ByteOrder.nativeOrder()).asFloatBuffer()
            val gpuCopy = FloatArray(checkPairs * 2).also { gpuVals.get(it) }
            GLES31.glUnmapBuffer(GLES31.GL_SHADER_STORAGE_BUFFER)

            // CPU: full workload, single thread, same math (timing) + expected values for the checked part
            val px = IntArray(pairs).also { inI.position(0); inI.get(it) }
            val rf = IntArray(pairs).also { refI.position(0); refI.get(it) }
            val acc = FloatArray(pairs * 2)
            val tc = SystemClock.elapsedRealtimeNanos()
            repeat(frames) {
                for (i in 0 until pairs) {
                    val a = px[i]; val r = rf[i]
                    val v0 = (a and 0xFFFF).toFloat(); val v1 = (a ushr 16).toFloat()
                    val d0 = (v0 - (r and 0xFFFF)) / 1023f; val d1 = (v1 - (r ushr 16)) / 1023f
                    acc[2 * i] += v0 / (1f + 400f * d0 * d0)
                    acc[2 * i + 1] += v1 / (1f + 400f * d1 * d1)
                }
            }
            val cpuMs = (SystemClock.elapsedRealtimeNanos() - tc) / 1e6

            var maxRel = 0.0
            for (k in 0 until checkPairs * 2) {
                val e = acc[k].toDouble(); val g = gpuCopy[k].toDouble()
                val rel = if (e == 0.0) abs(g) else abs(g - e) / abs(e)
                if (rel > maxRel) maxRel = rel
            }
            val note = if (maxRel < 1e-3) "GPU results match CPU" else "MISMATCH: GPU results differ from CPU (driver issue?)"
            return Result(renderer, version, gpuMs, cpuMs, uploadMs, maxRel, note)
        } finally {
            if (bufs[0] != 0) GLES31.glDeleteBuffers(3, bufs, 0)
            if (prog != 0) GLES31.glDeleteProgram(prog)
            EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(dpy, surf)
            EGL14.eglDestroyContext(dpy, ctx)
            EGL14.eglTerminate(dpy)
        }
    }
}
