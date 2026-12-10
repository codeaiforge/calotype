// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.ml

import org.junit.Assert.assertEquals
import org.junit.Test

class ModelsTest {
    @Test
    fun blazeface_short_range_has_896_anchors() {
        val a = BlazeFaceShortRange.anchors
        assertEquals(896, a.size)
        assertEquals(1f / 32, a.first().first, 1e-6f) // 16×16 grid, first cell centre
        assertEquals(1f / 16, a.last().first.let { 1f - it }, 1e-6f) // 8×8 grid, last cell centre
    }

    @Test
    fun letterbox_keeps_aspect_and_maps_boxes_back() {
        // A 200×100 image in a 128 input: scale 0.64, 32 px of padding above and below.
        val image = RgbImage(200, 100, ByteArray(200 * 100 * 3) { 0x7F })
        val (tensor, p) = toTensor(image, 128, letterbox = true)
        assertEquals(0.64f, p.scale, 1e-6f)
        assertEquals(32f, p.offsetY, 1e-4f)
        assertEquals(-1f, tensor[0], 0f) // padding row is black
        // One confident anchor at the input's centre, 32 px square: x 0.375..0.625 of the image
        // (128 px wide), y 0.25..0.75 (64 px tall after the letterbox).
        val regressors = FloatArray(896 * 16)
        val scores = FloatArray(896) { -10f }
        val centre = BlazeFaceShortRange.anchors.indexOfFirst { it == (0.53125f to 0.53125f) }
        scores[centre] = 10f
        regressors[centre * 16 + 0] = -0.03125f * 128 // shift the anchor centre to 0.5
        regressors[centre * 16 + 1] = -0.03125f * 128
        regressors[centre * 16 + 2] = 32f
        regressors[centre * 16 + 3] = 32f
        val f = decodeFaces(regressors, scores, p).single()
        assertEquals(0.375f, f.x0, 1e-4f)
        assertEquals(0.625f, f.x1, 1e-4f)
        assertEquals(0.25f, f.y0, 1e-4f)
        assertEquals(0.75f, f.y1, 1e-4f)
    }

    @Test
    fun overlapping_faces_are_merged() {
        val a = Face(0.1f, 0.1f, 0.5f, 0.5f, 0.9f)
        assertEquals(1f, iou(a, a), 1e-6f)
        assertEquals(0f, iou(a, Face(0.6f, 0.6f, 0.9f, 0.9f, 0.8f)), 0f)
    }
}
