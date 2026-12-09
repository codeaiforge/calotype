// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.gl

import android.opengl.GLES30

/** The viewfinder pass: preview plus overlays (grid, level, zebra, peaking) in one draw. */
internal object Shaders {
    const val VERTEX = """#version 300 es
in vec2 aPos;
uniform mat4 uTexMatrix;
uniform vec2 uCrop;
out vec2 vUv;
out vec2 vTex;
void main() {
    vUv = aPos * 0.5 + 0.5;
    vec2 st = 0.5 + (vUv - 0.5) * uCrop;          // centre-crop to fill the view
    vTex = (uTexMatrix * vec4(st, 0.0, 1.0)).xy;   // camera buffer transform (rotation, flip)
    gl_Position = vec4(aPos, 0.0, 1.0);
}
"""

    // Colours are Figma tokens: color/accent/default, color/white/20, color/text/primary,
    // color/bg/canvas.
    const val FRAGMENT = """#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
precision mediump float;
uniform samplerExternalOES uTex;
uniform vec2 uViewPx;
uniform float uDp;
uniform int uFlags;
uniform float uRoll;
in vec2 vUv;
in vec2 vTex;
out vec4 outColor;

const vec3 ACCENT = vec3(1.0, 0.690, 0.125);
const vec3 PRIMARY = vec3(0.949);
const vec3 CANVAS = vec3(0.043, 0.043, 0.047);
const vec3 W709 = vec3(0.2126, 0.7152, 0.0722);

float luma(vec2 t) { return dot(texture(uTex, t).rgb, W709); }

void main() {
    vec3 c = texture(uTex, vTex).rgb;
    vec2 p = vUv * uViewPx;
    float y = dot(c, W709);

    // Zebra: diagonal stripes where the preview is near clipping.
    if ((uFlags & 4) != 0 && y > 0.95 && mod(p.x + p.y, 12.0 * uDp) < 6.0 * uDp) {
        c = mix(c, CANVAS, 0.7);
    }
    // Focus peaking: strong local contrast (in-focus edges) highlighted in the accent. One extra
    // texture read against the diagonal neighbour (Roberts cross) catches edges in every
    // direction; measured on the Redmi as the only overlay with a real cost (budget 2 ms).
    if ((uFlags & 8) != 0) {
        float g = abs(luma(vTex + (dFdx(vTex) + dFdy(vTex)) * 1.5) - y);
        if (g > 0.12) c = ACCENT;
    }
    // Rule-of-thirds grid: 1 dp lines, white at 20 %.
    if ((uFlags & 1) != 0) {
        vec2 third = uViewPx / 3.0;
        vec2 d = min(abs(p - third), abs(p - 2.0 * third));
        if (min(d.x, d.y) < 0.5 * uDp) c = mix(c, vec3(1.0), 0.2);
    }
    // Level: two 56 dp segments with a 48 dp gap, 2 dp thick, held to the horizon;
    // amber within 1 degree of level.
    if ((uFlags & 2) != 0) {
        vec2 q = p - 0.5 * uViewPx;
        float cs = cos(-uRoll), sn = sin(-uRoll);
        q = vec2(cs * q.x - sn * q.y, sn * q.x + cs * q.y);
        float ax = abs(q.x);
        if (abs(q.y) < 1.0 * uDp && ax > 24.0 * uDp && ax < 80.0 * uDp) {
            c = abs(uRoll) < 0.01745 ? ACCENT : PRIMARY;
        }
    }
    outColor = vec4(c, 1.0);
}
"""

    fun link(vertex: String, fragment: String): Int {
        val program = GLES30.glCreateProgram()
        GLES30.glAttachShader(program, compile(GLES30.GL_VERTEX_SHADER, vertex))
        GLES30.glAttachShader(program, compile(GLES30.GL_FRAGMENT_SHADER, fragment))
        GLES30.glLinkProgram(program)
        val ok = IntArray(1)
        GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, ok, 0)
        check(ok[0] == GLES30.GL_TRUE) { "viewfinder program: ${GLES30.glGetProgramInfoLog(program)}" }
        return program
    }

    private fun compile(type: Int, source: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, source)
        GLES30.glCompileShader(shader)
        val ok = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, ok, 0)
        check(ok[0] == GLES30.GL_TRUE) { "viewfinder shader: ${GLES30.glGetShaderInfoLog(shader)}" }
        return shader
    }
}
